package org.board.report;

import org.board.member.MemberFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 처리되지 않은 신고가 있는 글·댓글은 작성자가 고치거나 지울 수 없다(docs/42). 관리자 삭제와 기각은 된다. */
@SpringBootTest
@AutoConfigureMockMvc
class ReportedContentLockIntegrationTest {

    static final String POST_LOCKED = "신고가 처리될 때까지 글을 수정하거나 삭제할 수 없습니다.";
    static final String COMMENT_LOCKED = "신고가 처리될 때까지 댓글을 수정하거나 삭제할 수 없습니다.";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private MockHttpSession signUpAndLogin(String email) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "회원"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    private MockHttpSession admin(String email) throws Exception {
        MockHttpSession session = signUpAndLogin(email);
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", email);
        return session;
    }

    private long createPost(MockHttpSession session) throws Exception {
        return idOf(mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private long createComment(MockHttpSession session, long postId) throws Exception {
        return idOf(mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private int report(MockHttpSession session, String target) throws Exception {
        return mockMvc.perform(post("/api/" + target + "/reports").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "SPAM"}
                                """))
                .andReturn().getResponse().getStatus();
    }

    private ResultActions editPost(MockHttpSession session, long postId) throws Exception {
        return mockMvc.perform(put("/api/posts/" + postId).session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title": "고친 제목", "content": "고친 본문"}
                        """));
    }

    private ResultActions editComment(MockHttpSession session, long commentId) throws Exception {
        return mockMvc.perform(put("/api/comments/" + commentId).session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"content": "고친 댓글"}
                        """));
    }

    private static long idOf(String body) {
        return Long.parseLong(body.replaceAll(".*?\"id\":([0-9]+).*", "$1"));
    }

    private long count(String table, long id) {
        return jdbcTemplate.queryForObject("select count(*) from " + table + " where id = ?", Long.class, id);
    }

    @Test
    void 신고된_글은_작성자가_고치거나_지울_수_없고_기각하면_다시_된다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@lock-post.com");
        MockHttpSession reporter = signUpAndLogin("reporter@lock-post.com");
        MockHttpSession admin = admin("admin@lock-post.com");
        long postId = createPost(writer);
        assertThat(report(reporter, "posts/" + postId)).isEqualTo(204);

        editPost(writer, postId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(POST_LOCKED));
        mockMvc.perform(put("/api/posts/" + postId).session(writer).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "제목", "content": "본문", "attachmentIds": []}
                                """))
                .andExpect(status().isConflict()); // 첨부만 바꾸는 수정도 막는다
        mockMvc.perform(delete("/api/posts/" + postId).session(writer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(POST_LOCKED));
        assertThat(jdbcTemplate.queryForObject("select title from post where id = ?", String.class, postId))
                .isEqualTo("제목");

        mockMvc.perform(post("/api/admin/reports/posts/" + postId + "/dismiss").session(admin))
                .andExpect(status().isNoContent());
        editPost(writer, postId).andExpect(status().isOk());
        mockMvc.perform(delete("/api/posts/" + postId).session(writer)).andExpect(status().isNoContent());
    }

    @Test
    void 신고된_글도_관리자는_지울_수_있다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@lock-post-admin.com");
        MockHttpSession reporter = signUpAndLogin("reporter@lock-post-admin.com");
        MockHttpSession admin = admin("admin@lock-post-admin.com");
        long postId = createPost(writer);
        report(reporter, "posts/" + postId);

        mockMvc.perform(delete("/api/posts/" + postId).session(admin)).andExpect(status().isNoContent());
        assertThat(count("post", postId)).isZero();
    }

    @Test
    void 신고된_댓글은_작성자가_고치거나_지울_수_없고_관리자는_지우며_기각하면_다시_된다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@lock-comment.com");
        MockHttpSession reporter = signUpAndLogin("reporter@lock-comment.com");
        MockHttpSession admin = admin("admin@lock-comment.com");
        long postId = createPost(writer);
        long dismissed = createComment(writer, postId);
        long removed = createComment(writer, postId);
        report(reporter, "comments/" + dismissed);
        report(reporter, "comments/" + removed);

        editComment(writer, dismissed)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(COMMENT_LOCKED));
        mockMvc.perform(delete("/api/comments/" + dismissed).session(writer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(COMMENT_LOCKED));
        // 신고되지 않은 글은 그대로 고칠 수 있다(댓글 신고는 글을 묶지 않음)
        editPost(writer, postId).andExpect(status().isOk());

        mockMvc.perform(delete("/api/comments/" + removed).session(admin)).andExpect(status().isNoContent());
        assertThat(count("comment", removed)).isZero();
        mockMvc.perform(post("/api/admin/reports/comments/" + dismissed + "/dismiss").session(admin))
                .andExpect(status().isNoContent());
        editComment(writer, dismissed).andExpect(status().isOk());
        mockMvc.perform(delete("/api/comments/" + dismissed).session(writer)).andExpect(status().isNoContent());
    }

    @Test
    void 작성자의_삭제와_신고가_겹치면_먼저_온_쪽만_된다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@lock-race.com");
        MockHttpSession reporter = signUpAndLogin("reporter@lock-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 20; round++) {
                long postId = createPost(writer);
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> reporting = executor.submit(() -> {
                    start.await();
                    return report(reporter, "posts/" + postId);
                });
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/posts/" + postId).session(writer))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                int deleted = deletion.get(10, TimeUnit.SECONDS);
                int reported = reporting.get(10, TimeUnit.SECONDS);
                if (deleted == 204) { // 삭제가 먼저: 신고는 없는 글이라 404
                    assertThat(reported).as("round %d report", round).isEqualTo(404);
                    assertThat(count("post", postId)).isZero();
                } else { // 신고가 먼저: 삭제는 409이고 글이 남는다
                    assertThat(deleted).as("round %d delete", round).isEqualTo(409);
                    assertThat(reported).as("round %d report", round).isEqualTo(204);
                    assertThat(count("post", postId)).isOne();
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
