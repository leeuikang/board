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

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 같은 글·댓글의 승인과 기각이 겹치면 글 잠금으로 차례로 처리된다(docs/41). 승인이 먼저면 기각은 404,
 * 기각이 먼저면 승인은 처리되지 않은 신고가 없어 409다. 500은 없고 한쪽만 처리된다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReportResolveConcurrencyIntegrationTest {

    private static final int ROUNDS = 20;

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

    private long create(MockHttpSession session, String url, String body) throws Exception {
        String response = mockMvc.perform(post(url).session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(response.replaceAll("^\\{\"id\":([0-9]+).*", "$1"));
    }

    private void report(MockHttpSession session, String url) throws Exception {
        mockMvc.perform(post(url).session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"SPAM\"}"))
                .andExpect(status().isNoContent());
    }

    private int send(MockHttpSession session, String url, String body) throws Exception {
        var request = post(url).session(session);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(request).andReturn().getResponse().getStatus();
    }

    private long count(String sql, long id) {
        return jdbcTemplate.queryForObject(sql, Long.class, id);
    }

    @Test
    void 같은_글과_댓글의_승인과_기각이_겹쳐도_한쪽만_처리된다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@resolve-race.com");
        MockHttpSession reporter = signUpAndLogin("reporter@resolve-race.com");
        MockHttpSession admin = signUpAndLogin("admin@resolve-race.com");
        MockHttpSession admin2 = signUpAndLogin("admin2@resolve-race.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where email like 'admin%@resolve-race.com'");
        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                long postId = create(writer, "/api/posts", """
                        {"board": "FREE", "title": "제목", "content": "본문"}
                        """);
                long otherPost = create(writer, "/api/posts", """
                        {"board": "FREE", "title": "제목", "content": "본문"}
                        """);
                long commentId = create(writer, "/api/posts/" + otherPost + "/comments", "{\"content\": \"댓글\"}");
                report(reporter, "/api/posts/" + postId + "/reports");
                report(reporter, "/api/comments/" + commentId + "/reports");
                CountDownLatch start = new CountDownLatch(1);

                Future<Integer> resolvePost = executor.submit(() -> {
                    start.await();
                    return send(admin, "/api/admin/reports/posts/" + postId + "/resolve", "{}");
                });
                Future<Integer> dismissPost = executor.submit(() -> {
                    start.await();
                    return send(admin2, "/api/admin/reports/posts/" + postId + "/dismiss", null);
                });
                Future<Integer> resolveComment = executor.submit(() -> {
                    start.await();
                    return send(admin, "/api/admin/reports/comments/" + commentId + "/resolve", "{}");
                });
                Future<Integer> dismissComment = executor.submit(() -> {
                    start.await();
                    return send(admin2, "/api/admin/reports/comments/" + commentId + "/dismiss", null);
                });
                start.countDown();

                int resolvedPost = resolvePost.get(15, TimeUnit.SECONDS);
                int dismissedPost = dismissPost.get(15, TimeUnit.SECONDS);
                if (resolvedPost == 204) {
                    assertThat(dismissedPost).as("round %d post dismiss", round).isEqualTo(404);
                    assertThat(count("select count(*) from post where id = ?", postId)).isZero();
                } else {
                    assertThat(resolvedPost).as("round %d post resolve", round).isEqualTo(409);
                    assertThat(dismissedPost).as("round %d post dismiss", round).isEqualTo(204);
                    assertThat(count("select count(*) from post where id = ?", postId)).isOne();
                }
                assertThat(count("""
                        select count(*) from admin_audit_log where target_type = 'POST' and target_id = cast(? as varchar)
                        """, postId)).as("round %d post audit", round).isOne();

                int resolvedComment = resolveComment.get(15, TimeUnit.SECONDS);
                int dismissedComment = dismissComment.get(15, TimeUnit.SECONDS);
                if (resolvedComment == 204) {
                    assertThat(dismissedComment).as("round %d comment dismiss", round).isEqualTo(404);
                    assertThat(count("select count(*) from comment where id = ?", commentId)).isZero();
                } else {
                    assertThat(resolvedComment).as("round %d comment resolve", round).isEqualTo(409);
                    assertThat(dismissedComment).as("round %d comment dismiss", round).isEqualTo(204);
                    assertThat(count("select count(*) from comment where id = ?", commentId)).isOne();
                }
                assertThat(count("""
                        select count(*) from admin_audit_log where target_type = 'COMMENT' and target_id = cast(? as varchar)
                        """, commentId)).as("round %d comment audit", round).isOne();
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
