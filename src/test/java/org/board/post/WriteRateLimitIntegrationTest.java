package org.board.post;

import org.board.member.MemberFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 글·댓글 작성 속도 제한(docs/20), 글 수정 속도 제한(docs/36), 파일 올리기 한도(docs/42). 기준 시간이 지나는 경우는 WriteRateLimiterTest에서 확인한다. */
@SpringBootTest(properties = {
        "board.write-limit.post=3",
        "board.write-limit.comment=10",
        "board.write-limit.post-edit=5",
        "board.write-limit.attachment=10",
        "board.write-limit.window=1m"
})
@AutoConfigureMockMvc
class WriteRateLimitIntegrationTest {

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

    private ResultActions writePost(MockHttpSession session) throws Exception {
        return mockMvc.perform(post("/api/posts").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"board": "FREE", "title": "제목", "content": "본문"}
                        """));
    }

    private long createPost(MockHttpSession session) throws Exception {
        String body = writePost(session).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return idOf(body);
    }

    private ResultActions writeComment(MockHttpSession session, long postId, String content) throws Exception {
        return mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"content": "%s"}
                        """.formatted(content)));
    }

    private ResultActions editPost(MockHttpSession session, long postId, String title) throws Exception {
        return mockMvc.perform(put("/api/posts/" + postId).session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title": "%s", "content": "본문"}
                        """.formatted(title)));
    }

    private long revisionsBy(String email) {
        return jdbcTemplate.queryForObject("select count(*) from post_revision r join post p on r.post_id = p.id"
                + " join member m on p.member_id = m.id where m.email = ?", Long.class, email);
    }

    private static long idOf(String body) {
        return Long.parseLong(body.replaceAll(".*?\"id\":([0-9]+).*", "$1"));
    }

    private long postsBy(String email) {
        return jdbcTemplate.queryForObject(
                "select count(*) from post p join member m on p.member_id = m.id where m.email = ?", Long.class, email);
    }

    @Test
    void 한도만큼_글을_쓰면_다음_글은_429이고_Retry_After를_준다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@limit-post.com");
        for (int i = 0; i < 3; i++) {
            createPost(writer);
        }

        String retryAfter = writePost(writer)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.message").value("글을 너무 자주 작성했습니다. 잠시 후 다시 시도해 주세요."))
                .andReturn().getResponse().getHeader("Retry-After");

        assertThat(Long.parseLong(retryAfter)).isBetween(1L, 60L);
        assertThat(postsBy("writer@limit-post.com")).isEqualTo(3);
    }

    @Test
    void 한도만큼_댓글을_쓰면_다음_댓글과_답글은_429다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@limit-comment.com");
        MockHttpSession commenter = signUpAndLogin("commenter@limit-comment.com");
        long postId = createPost(writer);
        long firstCommentId = idOf(writeComment(commenter, postId, "댓글")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        for (int i = 1; i < 10; i++) {
            writeComment(commenter, postId, "댓글").andExpect(status().isCreated());
        }

        writeComment(commenter, postId, "댓글")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.message").value("댓글을 너무 자주 작성했습니다. 잠시 후 다시 시도해 주세요."));
        mockMvc.perform(post("/api/posts/" + postId + "/comments").session(commenter)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "답글", "parentId": %d}
                                """.formatted(firstCommentId)))
                .andExpect(status().isTooManyRequests());
        // 글 작성 한도는 따로 센다
        writePost(commenter).andExpect(status().isCreated());
    }

    @Test
    void 다른_회원은_영향을_받지_않는다() throws Exception {
        MockHttpSession spammer = signUpAndLogin("spammer@limit-other.com");
        MockHttpSession other = signUpAndLogin("other@limit-other.com");
        for (int i = 0; i < 3; i++) {
            createPost(spammer);
        }
        writePost(spammer).andExpect(status().isTooManyRequests());

        for (int i = 0; i < 3; i++) {
            createPost(other);
        }
    }

    @Test
    void 관리자는_제한받지_않는다() throws Exception {
        MockHttpSession admin = signUpAndLogin("admin@limit-admin.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", "admin@limit-admin.com");

        long postId = 0;
        for (int i = 0; i < 5; i++) {
            postId = createPost(admin);
        }
        for (int i = 0; i < 12; i++) {
            writeComment(admin, postId, "공지 댓글").andExpect(status().isCreated());
        }
        for (int i = 0; i < 7; i++) {
            editPost(admin, postId, "공지 수정" + i).andExpect(status().isOk());
        }
    }

    @Test
    void 작성_한도에_닿아도_수정_삭제_좋아요는_작성_한도에_걸리지_않는다() throws Exception {
        // 글 수정은 작성 한도와 따로 센다(docs/36, 아래 수정 한도 테스트)
        MockHttpSession writer = signUpAndLogin("writer@limit-other-ops.com");
        MockHttpSession fan = signUpAndLogin("fan@limit-other-ops.com");
        long postId = createPost(writer);
        long otherPostId = createPost(writer);
        createPost(writer);
        long commentId = 0;
        for (int i = 0; i < 10; i++) {
            commentId = idOf(writeComment(writer, postId, "댓글")
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        }
        writePost(writer).andExpect(status().isTooManyRequests());
        writeComment(writer, postId, "댓글").andExpect(status().isTooManyRequests());

        mockMvc.perform(put("/api/posts/" + postId).session(writer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "수정", "content": "수정 본문"}
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/comments/" + commentId).session(writer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "수정 댓글"}
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/posts/" + postId + "/likes").session(writer)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/posts/" + postId + "/likes").session(writer)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/comments/" + commentId).session(writer)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/posts/" + otherPostId).session(writer)).andExpect(status().isNoContent());
        // 지워도 한도는 돌아오지 않는다(성공한 작성 수로 센다)
        writePost(writer).andExpect(status().isTooManyRequests());
        // 다른 회원의 좋아요도 그대로
        mockMvc.perform(post("/api/posts/" + postId + "/likes").session(fan)).andExpect(status().isNoContent());
    }

    @Test
    void 실패한_작성_요청은_한도에_세지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@limit-failed.com");
        long postId = createPost(writer);
        long otherPostId = createPost(writer);
        long otherPostCommentId = idOf(writeComment(writer, otherPostId, "다른 글 댓글")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/posts").session(writer)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"board": "FREE", "title": "", "content": "본문"}
                                    """))
                    .andExpect(status().isBadRequest());
            writeComment(writer, 999_999, "없는 글").andExpect(status().isNotFound());
            mockMvc.perform(post("/api/posts/" + postId + "/comments").session(writer)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"content": "답글", "parentId": 999999}
                                    """))
                    .andExpect(status().isNotFound());
            mockMvc.perform(post("/api/posts/" + postId + "/comments").session(writer)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"content": "답글", "parentId": %d}
                                    """.formatted(otherPostCommentId)))
                    .andExpect(status().isBadRequest());
        }

        createPost(writer); // 글 2개 + 이 글 = 한도 3
        writePost(writer).andExpect(status().isTooManyRequests());
        for (int i = 1; i < 10; i++) { // 다른 글 댓글 1개 + 9개 = 한도 10
            writeComment(writer, postId, "댓글").andExpect(status().isCreated());
        }
        writeComment(writer, postId, "댓글").andExpect(status().isTooManyRequests());
    }

    @Test
    void 동시에_한도보다_많이_보내도_한도만큼만_저장된다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@limit-race.com");
        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Integer> statuses = new ArrayList<>();
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return writePost(writer).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                statuses.add(result.get(10, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(statuses).containsOnly(201, 429);
        assertThat(statuses).filteredOn(s -> s == 201).hasSize(3);
        assertThat(postsBy("writer@limit-race.com")).isEqualTo(3);
    }

    @Test
    void 동시에_한도보다_많이_댓글을_보내도_한도만큼만_저장된다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@limit-comment-race.com");
        MockHttpSession commenter = signUpAndLogin("commenter@limit-comment-race.com");
        long postId = createPost(writer);
        int threads = 16;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Integer> statuses = new ArrayList<>();
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return writeComment(commenter, postId, "댓글").andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                statuses.add(result.get(10, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(statuses).containsOnly(201, 429);
        assertThat(statuses).filteredOn(s -> s == 201).hasSize(10);
        assertThat(jdbcTemplate.queryForObject("select count(*) from comment where post_id = ?", Long.class, postId))
                .isEqualTo(10);
    }

    @Test
    void 한도만큼_글을_고치면_다음_수정은_429이고_이력을_남기지_않는_수정은_세지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@limit-edit.com");
        long postId = createPost(writer);
        long otherPostId = createPost(writer);
        // 같은 값으로 고치거나 게시판만 옮기면 이력이 남지 않아 세지 않는다
        for (int i = 0; i < 3; i++) {
            editPost(writer, postId, "제목").andExpect(status().isOk());
        }
        mockMvc.perform(put("/api/posts/" + postId).session(writer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "QNA", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isOk());
        for (int i = 0; i < 5; i++) { // 두 글을 합쳐 센다(회원 단위)
            editPost(writer, i % 2 == 0 ? postId : otherPostId, "수정" + i).andExpect(status().isOk());
        }

        String retryAfter = editPost(writer, otherPostId, "한도 초과")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.message").value("글을 너무 자주 수정했습니다. 잠시 후 다시 시도해 주세요."))
                .andReturn().getResponse().getHeader("Retry-After");

        assertThat(Long.parseLong(retryAfter)).isBetween(1L, 60L);
        assertThat(revisionsBy("writer@limit-edit.com")).isEqualTo(5);
        // 한도에 닿아도 바뀐 것이 없는 수정은 그대로 되고, 글 작성 한도는 따로 센다
        editPost(writer, otherPostId, "수정3").andExpect(status().isOk());
        writePost(writer).andExpect(status().isCreated());
    }

    @Test
    void 동시에_여러_글을_한도보다_많이_고쳐도_한도만큼만_이력이_남는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@limit-edit-race.com");
        long[] postIds = {createPost(writer), createPost(writer), createPost(writer)};
        int threads = 12;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Integer> statuses = new ArrayList<>();
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                long postId = postIds[i % postIds.length];
                String title = "수정" + i;
                results.add(executor.submit(() -> {
                    start.await();
                    return editPost(writer, postId, title).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                statuses.add(result.get(10, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(statuses).containsOnly(200, 429);
        assertThat(statuses).filteredOn(s -> s == 200).hasSize(5);
        assertThat(revisionsBy("writer@limit-edit-race.com")).isEqualTo(5);
    }

    @Test
    void 한도만큼_파일을_올리면_다음_올리기는_429이고_실패한_올리기는_세지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@limit-attachment.com");
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        mockMvc.perform(multipart("/api/attachments").session(writer)
                        .file(new MockMultipartFile("file", "a.txt", "text/plain", "text".getBytes())))
                .andExpect(status().isBadRequest());
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(multipart("/api/attachments").session(writer)
                            .file(new MockMultipartFile("file", "a.png", "image/png", png)))
                    .andExpect(status().isCreated());
        }

        mockMvc.perform(multipart("/api/attachments").session(writer)
                        .file(new MockMultipartFile("file", "a.png", "image/png", png)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.message").value("파일을 너무 자주 올렸습니다. 잠시 후 다시 시도해 주세요."));
        assertThat(jdbcTemplate.queryForObject("select count(*) from attachment a join member m on a.uploader_id = m.id"
                + " where m.email = ?", Long.class, "writer@limit-attachment.com")).isEqualTo(10);
        // 프로필 이미지(docs/53)도 첨부와 합쳐서 센다
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/members/me/profile-image").session(writer)
                        .file(new MockMultipartFile("file", "a.png", "image/png", png)))
                .andExpect(status().isTooManyRequests());
    }
}
