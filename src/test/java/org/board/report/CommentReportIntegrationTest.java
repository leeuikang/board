package org.board.report;

import org.board.member.MemberFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 댓글 신고 전체 흐름과 댓글 삭제와의 경합(docs/17). 다른 테스트와 DB를 같이 쓰므로 이 테스트의 댓글로만 확인한다. */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class CommentReportIntegrationTest {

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

    private void setRoleInDb(String email, String role) {
        jdbcTemplate.update("update member set role = ? where email = ?", role, email);
    }

    private long idOf(String body) {
        return Long.parseLong(body.replaceAll("^\\{\"id\":([0-9]+).*", "$1"));
    }

    private long createPost(MockHttpSession session) throws Exception {
        return idOf(mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private long createComment(MockHttpSession session, long postId) throws Exception {
        return idOf(mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "신고될 댓글"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private int report(MockHttpSession session, long commentId) throws Exception {
        return mockMvc.perform(post("/api/comments/" + commentId + "/reports").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "SPAM"}
                                """))
                .andReturn().getResponse().getStatus();
    }

    private String reportCountOf(long commentId) {
        return "$.content[?(@.commentId == %d)].reportCount".formatted(commentId);
    }

    @Test
    void 신고하고_관리자가_목록을_보고_댓글을_지우면_신고도_지워진다(CapturedOutput output) throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@creport.com");
        MockHttpSession reporter = signUpAndLogin("reporter@creport.com");
        MockHttpSession admin = signUpAndLogin("admin@creport.com");
        setRoleInDb("admin@creport.com", "ADMIN");
        long postId = createPost(writer);
        long spam = createComment(writer, postId);
        long fine = createComment(writer, postId);

        assertThat(report(reporter, spam)).isEqualTo(204);
        assertThat(report(reporter, spam)).isEqualTo(409);
        assertThat(report(writer, spam)).isEqualTo(400);
        assertThat(report(reporter, 999_999L)).isEqualTo(404);
        assertThat(report(reporter, fine)).isEqualTo(204);

        mockMvc.perform(get("/api/admin/reports/comments").session(reporter)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/reports/comments").session(admin).param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(reportCountOf(spam)).value(1))
                .andExpect(jsonPath("$.content[?(@.commentId == %d)].postId".formatted(spam)).value((int) postId));

        mockMvc.perform(delete("/api/comments/" + spam).session(admin)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/admin/reports/comments/" + fine + "/dismiss").session(admin))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/admin/reports/comments").session(admin).param("size", "100"))
                .andExpect(jsonPath(reportCountOf(spam), empty()))
                .andExpect(jsonPath(reportCountOf(fine), empty()));
        mockMvc.perform(post("/api/admin/reports/comments/999999/dismiss").session(admin))
                .andExpect(status().isNotFound());
        assertThat(jdbcTemplate.queryForObject("select count(*) from comment_report where comment_id = ?",
                Long.class, spam)).isZero();
        assertThat(output).contains("event=COMMENT_REPORTS_DISMISSED")
                .contains("commentId=" + fine + " count=1")
                .doesNotContain("신고될 댓글"); // 지운 댓글 내용은 남기지 않는다
    }

    @Test
    void 답글이_달려_삭제_표시된_댓글은_신고할_수_없고_기존_신고는_목록에서_사라진다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@creport-tomb.com");
        MockHttpSession reporter = signUpAndLogin("reporter@creport-tomb.com");
        MockHttpSession admin = signUpAndLogin("admin@creport-tomb.com");
        setRoleInDb("admin@creport-tomb.com", "ADMIN");
        long postId = createPost(writer);
        long parent = createComment(writer, postId);
        mockMvc.perform(post("/api/posts/" + postId + "/comments").session(reporter)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "답글", "parentId": %d}
                                """.formatted(parent)))
                .andExpect(status().isCreated());
        assertThat(report(reporter, parent)).isEqualTo(204);
        mockMvc.perform(get("/api/admin/reports/comments").session(admin).param("size", "100"))
                .andExpect(jsonPath(reportCountOf(parent)).value(1));

        // 신고된 댓글은 작성자가 지울 수 없어(docs/42) 관리자가 지운다. 답글이 있어 삭제 표시만 된다
        mockMvc.perform(delete("/api/comments/" + parent).session(admin)).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/admin/reports/comments").session(admin).param("size", "100"))
                .andExpect(jsonPath(reportCountOf(parent), empty()));
        assertThat(report(admin, parent)).isEqualTo(404);
    }

    @Test
    void 댓글_삭제와_신고가_겹쳐도_500이_아니고_지워진_댓글의_신고가_남지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@creport-race.com");
        MockHttpSession reporter = signUpAndLogin("reporter@creport-race.com");
        // 신고된 댓글은 작성자가 지울 수 없어(docs/42) 관리자가 지운다
        MockHttpSession admin = signUpAndLogin("admin@creport-race.com");
        setRoleInDb("admin@creport-race.com", "ADMIN");
        long postId = createPost(writer);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 20; round++) {
                long commentId = createComment(writer, postId);
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> reporting = executor.submit(() -> {
                    start.await();
                    return report(reporter, commentId);
                });
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/comments/" + commentId).session(admin))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(deletion.get(10, TimeUnit.SECONDS)).as("round %d delete", round).isEqualTo(204);
                // 삭제보다 먼저 처리되면 204, 늦으면 댓글이 없어 404
                assertThat(reporting.get(10, TimeUnit.SECONDS)).as("round %d report", round).isIn(204, 404);
                assertThat(jdbcTemplate.queryForObject("select count(*) from comment_report where comment_id = ?",
                        Long.class, commentId)).as("round %d rows", round).isZero();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 삭제_표시와_신고가_겹쳐도_처리되지_않은_신고가_남지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@creport-tomb-race.com");
        MockHttpSession reporter = signUpAndLogin("reporter@creport-tomb-race.com");
        // 신고된 댓글은 작성자가 지울 수 없어(docs/42) 관리자가 지운다
        MockHttpSession admin = signUpAndLogin("admin@creport-tomb-race.com");
        setRoleInDb("admin@creport-tomb-race.com", "ADMIN");
        long postId = createPost(writer);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 20; round++) {
                long parent = createComment(writer, postId);
                mockMvc.perform(post("/api/posts/" + postId + "/comments").session(writer)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"content": "답글", "parentId": %d}
                                        """.formatted(parent)))
                        .andExpect(status().isCreated());
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> reporting = executor.submit(() -> {
                    start.await();
                    return report(reporter, parent);
                });
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/comments/" + parent).session(admin))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(deletion.get(10, TimeUnit.SECONDS)).as("round %d delete", round).isEqualTo(204);
                int reportStatus = reporting.get(10, TimeUnit.SECONDS);
                long stored = jdbcTemplate.queryForObject(
                        "select count(*) from comment_report where comment_id = ?", Long.class, parent);
                if (reportStatus == 204) {
                    // 신고가 먼저: 행은 남고, 삭제 표시될 때 처리됨으로 바뀐다
                    assertThat(stored).as("round %d rows", round).isEqualTo(1);
                } else {
                    // 삭제 표시가 먼저: 신고는 404이고 저장되지 않는다
                    assertThat(reportStatus).as("round %d report", round).isEqualTo(404);
                    assertThat(stored).as("round %d rows", round).isZero();
                }
                assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from comment_report where comment_id = ? and dismissed_at is null",
                        Long.class, parent)).as("round %d pending", round).isZero();
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
