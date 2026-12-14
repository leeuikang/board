package org.board.comment;

import org.board.member.MemberFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 댓글 좋아요(docs/37). */
@SpringBootTest
@AutoConfigureMockMvc
class CommentLikeIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private MockHttpSession signUpAndLogin(String email, String nickname) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "%s"}
                                """.formatted(email, nickname)))
                .andExpect(status().isCreated());
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        return login(email);
    }

    private MockHttpSession login(String email) throws Exception {
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    private long memberId(String email) {
        return jdbcTemplate.queryForObject("select id from member where email = ?", Long.class, email);
    }

    private long createPost(MockHttpSession session) throws Exception {
        String body = mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "글", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return idOf(body);
    }

    private long createComment(MockHttpSession session, long postId, Long parentId) throws Exception {
        String body = mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글", "parentId": %s}
                                """.formatted(parentId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return idOf(body);
    }

    private static long idOf(String body) {
        return Long.parseLong(body.replaceFirst(".*?\"id\":([0-9]+).*", "$1"));
    }

    private long likeCount(long commentId) {
        return jdbcTemplate.queryForObject("select like_count from comment where id = ?", Long.class, commentId);
    }

    private long likeRows(long commentId) {
        return jdbcTemplate.queryForObject("select count(*) from comment_like where comment_id = ?", Long.class,
                commentId);
    }

    @Test
    void 좋아요_중복_취소가_likeCount에_반영되고_목록에_나온다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@clike.com", "작성자");
        MockHttpSession fan = signUpAndLogin("fan@clike.com", "팬");
        long postId = createPost(writer);
        long commentId = createComment(writer, postId, null);
        long replyId = createComment(fan, postId, commentId);

        mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(fan)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(fan)).andExpect(status().isNoContent());
        // 자기 댓글에도 누를 수 있다
        mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(writer)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/comments/" + replyId + "/likes").session(writer)).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/posts/" + postId + "/comments"))
                .andExpect(jsonPath("$.content[0].likeCount").value(2))
                .andExpect(jsonPath("$.content[0].replies[0].likeCount").value(1));
        mockMvc.perform(get("/api/comments/" + commentId + "/replies"))
                .andExpect(jsonPath("$.content[0].likeCount").value(1));
        mockMvc.perform(get("/api/members/me/comments").session(writer))
                .andExpect(jsonPath("$.content[0].likeCount").value(2));

        mockMvc.perform(delete("/api/comments/" + commentId + "/likes").session(fan)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/comments/" + commentId + "/likes").session(fan)).andExpect(status().isNoContent());
        assertThat(likeCount(commentId)).isEqualTo(1);
        assertThat(likeRows(commentId)).isEqualTo(1);
    }

    @Test
    void 없는_댓글이면_404_비로그인이면_401이다() throws Exception {
        MockHttpSession me = signUpAndLogin("me@clike.com", "나");

        mockMvc.perform(post("/api/comments/99999/likes").session(me)).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/comments/99999/likes").session(me)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/comments/1/likes")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/comments/1/likes")).andExpect(status().isUnauthorized());
    }

    @Test
    void 삭제_표시된_댓글에는_좋아요할_수_없고_취소는_된다() throws Exception {
        MockHttpSession writer = signUpAndLogin("deleted-writer@clike.com", "작성자");
        MockHttpSession fan = signUpAndLogin("deleted-fan@clike.com", "팬");
        long postId = createPost(writer);
        long commentId = createComment(writer, postId, null);
        createComment(fan, postId, commentId); // 답글이 있어 삭제 표시만 된다
        mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(fan)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/comments/" + commentId).session(writer)).andExpect(status().isNoContent());

        mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(writer)).andExpect(status().isNotFound());
        // 가려지기 전에 누른 좋아요는 거둘 수 있다
        mockMvc.perform(delete("/api/comments/" + commentId + "/likes").session(fan)).andExpect(status().isNoContent());
        assertThat(likeCount(commentId)).isZero();
        assertThat(likeRows(commentId)).isZero();
    }

    @Test
    void 신고로_숨긴_댓글은_작성자와_관리자만_좋아요할_수_있다() throws Exception {
        MockHttpSession writer = signUpAndLogin("hidden-writer@clike.com", "작성자");
        MockHttpSession other = signUpAndLogin("hidden-other@clike.com", "다른");
        signUpAndLogin("hidden-admin@clike.com", "관리자");
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", "hidden-admin@clike.com");
        MockHttpSession admin = login("hidden-admin@clike.com");
        long postId = createPost(writer);
        long commentId = createComment(writer, postId, null);
        mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(other)).andExpect(status().isNoContent());
        jdbcTemplate.update("update comment set hidden_at = current_timestamp where id = ?", commentId);

        mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(other)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(writer)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(admin)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/comments/" + commentId + "/likes").session(other)).andExpect(status().isNoContent());
        assertThat(likeCount(commentId)).isEqualTo(2);
    }

    @Test
    void 작성자를_차단했으면_좋아요할_수_없고_취소는_된다() throws Exception {
        MockHttpSession writer = signUpAndLogin("blocked-writer@clike.com", "작성자");
        MockHttpSession blocker = signUpAndLogin("blocker@clike.com", "차단");
        long postId = createPost(writer);
        long commentId = createComment(writer, postId, null);
        mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(blocker)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/members/" + memberId("blocked-writer@clike.com") + "/block").session(blocker))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(blocker)).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/comments/" + commentId + "/likes").session(blocker))
                .andExpect(status().isNoContent());
        assertThat(likeCount(commentId)).isZero();
    }

    @Test
    void 댓글이나_글을_지우면_댓글_좋아요도_지워진다() throws Exception {
        MockHttpSession writer = signUpAndLogin("cascade-writer@clike.com", "작성자");
        MockHttpSession fan = signUpAndLogin("cascade-fan@clike.com", "팬");
        long postId = createPost(writer);
        long first = createComment(writer, postId, null);
        long second = createComment(writer, postId, null);
        mockMvc.perform(post("/api/comments/" + first + "/likes").session(fan)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/comments/" + second + "/likes").session(fan)).andExpect(status().isNoContent());

        mockMvc.perform(delete("/api/comments/" + first).session(writer)).andExpect(status().isNoContent());
        assertThat(likeRows(first)).isZero();
        mockMvc.perform(delete("/api/posts/" + postId).session(writer)).andExpect(status().isNoContent());
        assertThat(likeRows(second)).isZero();
    }

    @Test
    void 탈퇴하면_댓글_좋아요가_지워지고_likeCount가_줄어든다() throws Exception {
        MockHttpSession writer = signUpAndLogin("withdraw-writer@clike.com", "작성자");
        MockHttpSession fan = signUpAndLogin("withdraw-fan@clike.com", "팬");
        MockHttpSession other = signUpAndLogin("withdraw-other@clike.com", "다른");
        long firstPost = createPost(writer);
        long secondPost = createPost(writer);
        long a = createComment(writer, firstPost, null);
        long b = createComment(writer, secondPost, null);
        mockMvc.perform(post("/api/posts/" + firstPost + "/likes").session(fan)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/comments/" + a + "/likes").session(fan)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/comments/" + b + "/likes").session(fan)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/comments/" + a + "/likes").session(other)).andExpect(status().isNoContent());

        mockMvc.perform(delete("/api/members/me").session(fan)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        assertThat(likeCount(a)).isEqualTo(1);
        assertThat(likeCount(b)).isZero();
        assertThat(likeRows(a)).isEqualTo(1);
        assertThat(likeRows(b)).isZero();
        mockMvc.perform(get("/api/posts/" + firstPost)).andExpect(jsonPath("$.likeCount").value(0));
        // 댓글만 좋아요한 글의 좋아요 수는 줄이지 않는다
        mockMvc.perform(get("/api/posts/" + secondPost)).andExpect(jsonPath("$.likeCount").value(0));
    }

    @Test
    void 탈퇴와_댓글_좋아요가_겹쳐도_좋아요_수가_행_수와_같다() throws Exception {
        MockHttpSession writer = signUpAndLogin("wrace-writer@clike.com", "작성자");
        MockHttpSession leaver = signUpAndLogin("wrace-leaver@clike.com", "탈퇴");
        long leaverId = memberId("wrace-leaver@clike.com");
        int others = 4;
        List<MockHttpSession> sessions = new ArrayList<>();
        for (int i = 0; i < others; i++) {
            sessions.add(signUpAndLogin("wrace-other" + i + "@clike.com", "다른" + i));
        }
        long postId = createPost(writer);
        long commentId = createComment(writer, postId, null);
        mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(leaver)).andExpect(status().isNoContent());

        // 탈퇴하는 회원 자신의 좋아요(i == others + 1)와 다른 회원들의 좋아요가 탈퇴(i == others)와 겹친다
        List<Integer> statuses = runConcurrently(others + 2, i -> i == others
                ? mockMvc.perform(delete("/api/members/me").session(leaver)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """)).andReturn().getResponse().getStatus()
                : mockMvc.perform(post("/api/comments/" + commentId + "/likes")
                        .session(i == others + 1 ? leaver : sessions.get(i))).andReturn().getResponse().getStatus());

        assertThat(statuses.get(others)).isEqualTo(204);
        assertThat(statuses.subList(0, others)).containsOnly(204);
        assertThat(statuses.get(others + 1)).isIn(204, 401);
        assertThat(jdbcTemplate.queryForObject("select count(*) from comment_like where member_id = ?", Long.class,
                leaverId)).isZero();
        assertThat(likeRows(commentId)).isEqualTo(others);
        assertThat(likeCount(commentId)).isEqualTo(others);
    }

    @Test
    void 좋아요와_글_삭제가_겹쳐도_500이_나지_않고_좋아요가_남지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("pdel-race-writer@clike.com", "작성자");
        int fans = 6;
        List<MockHttpSession> sessions = new ArrayList<>();
        for (int i = 0; i < fans; i++) {
            sessions.add(signUpAndLogin("pdel-race-fan" + i + "@clike.com", "팬" + i));
        }
        long postId = createPost(writer);
        long commentId = createComment(writer, postId, null);

        List<Integer> statuses = runConcurrently(fans + 1, i -> i == fans
                ? mockMvc.perform(delete("/api/posts/" + postId).session(writer)).andReturn().getResponse().getStatus()
                : mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(sessions.get(i)))
                        .andReturn().getResponse().getStatus());

        assertThat(statuses.get(fans)).isEqualTo(204);
        assertThat(statuses.subList(0, fans)).allMatch(s -> s == 204 || s == 404);
        assertThat(likeRows(commentId)).isZero();
    }

    @Test
    void 같은_회원이_동시에_좋아요해도_모두_204이고_한_번만_센다() throws Exception {
        MockHttpSession writer = signUpAndLogin("race-writer@clike.com", "작성자");
        MockHttpSession fan = signUpAndLogin("race-fan@clike.com", "팬");
        long postId = createPost(writer);
        long commentId = createComment(writer, postId, null);

        List<Integer> statuses = runConcurrently(8,
                i -> mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(fan))
                        .andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(204);
        assertThat(likeCount(commentId)).isEqualTo(1);
        assertThat(likeRows(commentId)).isEqualTo(1);
    }

    @Test
    void 좋아요와_댓글_삭제가_겹쳐도_500이_나지_않고_좋아요가_남지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("del-race-writer@clike.com", "작성자");
        int fans = 6;
        List<MockHttpSession> sessions = new ArrayList<>();
        for (int i = 0; i < fans; i++) {
            sessions.add(signUpAndLogin("del-race-fan" + i + "@clike.com", "팬" + i));
        }
        long postId = createPost(writer);
        long commentId = createComment(writer, postId, null);

        List<Integer> statuses = runConcurrently(fans + 1, i -> i == fans
                ? mockMvc.perform(delete("/api/comments/" + commentId).session(writer)).andReturn().getResponse().getStatus()
                : mockMvc.perform(post("/api/comments/" + commentId + "/likes").session(sessions.get(i)))
                        .andReturn().getResponse().getStatus());

        assertThat(statuses.get(fans)).isEqualTo(204);
        assertThat(statuses.subList(0, fans)).allMatch(s -> s == 204 || s == 404);
        assertThat(likeRows(commentId)).isZero();
    }

    private interface Request {
        int perform(int index) throws Exception;
    }

    private static List<Integer> runConcurrently(int threads, Request request) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            int index = i;
            futures.add(executor.submit(() -> {
                start.await();
                return request.perform(index);
            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> future : futures) {
            statuses.add(future.get(10, TimeUnit.SECONDS));
        }
        executor.shutdown();
        return statuses;
    }
}
