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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 신고는 좋아요처럼 회원 → 글 순서로 잠근다(docs/10·13). 탈퇴·글 삭제와 겹쳐도 500이 없고,
 * 탈퇴가 먼저 끝나 401을 받은 신고는 남지 않는다(탈퇴 전에 접수된 신고는 남는다).
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReportWithdrawConcurrencyIntegrationTest {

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

    private long createPost(MockHttpSession session) throws Exception {
        String body = mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll(".*\"id\":([0-9]+).*", "$1"));
    }

    @Test
    void 탈퇴_신고_글_삭제가_동시에_와도_500이_아니고_401을_받은_신고는_남지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@report-race.com");
        // 신고된 글은 작성자가 지울 수 없어(docs/42) 관리자가 지운다
        MockHttpSession admin = signUpAndLogin("admin@report-race.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", "admin@report-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                String leaverEmail = "leaver" + round + "@report-race.com";
                MockHttpSession leaver = signUpAndLogin(leaverEmail);
                // 탈퇴하면 그 세션이 무효화되므로 스레드마다 세션을 따로 쓴다
                MockHttpSession leaverForReport = login(leaverEmail);
                MockHttpSession leaverForReport2 = login(leaverEmail);
                long leaverId = jdbcTemplate.queryForObject(
                        "select id from member where email = ?", Long.class, leaverEmail);
                long reportedAndDeleted = createPost(writer);
                long reportedOnly = createPost(writer);
                CountDownLatch start = new CountDownLatch(1);

                Future<Integer> withdraw = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/members/me").session(leaver)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"password": "password1"}
                                            """))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> reportOnly = executor.submit(() -> {
                    start.await();
                    return report(leaverForReport, reportedOnly);
                });
                Future<Integer> reportDeleted = executor.submit(() -> {
                    start.await();
                    return report(leaverForReport2, reportedAndDeleted);
                });
                Future<Integer> deletePost = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/posts/" + reportedAndDeleted).session(admin))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(withdraw.get(15, TimeUnit.SECONDS)).as("round %d withdraw", round).isEqualTo(204);
                assertThat(deletePost.get(15, TimeUnit.SECONDS)).as("round %d delete", round).isEqualTo(204);
                int reportOnlyStatus = reportOnly.get(15, TimeUnit.SECONDS);
                assertThat(reportOnlyStatus).as("round %d report", round).isIn(204, 401);
                // 지워지는 글에 대한 신고: 먼저 들어가면 204(그 뒤 글과 함께 지워짐), 글 삭제가 먼저면 404, 탈퇴가 먼저면 401
                assertThat(reportDeleted.get(15, TimeUnit.SECONDS)).as("round %d report on deleted", round)
                        .isIn(204, 401, 404);

                assertThat(reportCount(leaverId, reportedOnly)).as("round %d stored report", round)
                        .isEqualTo(reportOnlyStatus == 204 ? 1 : 0);
                assertThat(reportCount(leaverId, reportedAndDeleted)).as("round %d cascaded", round).isZero();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private int report(MockHttpSession session, long postId) throws Exception {
        return mockMvc.perform(post("/api/posts/" + postId + "/reports").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "SPAM"}
                                """))
                .andReturn().getResponse().getStatus();
    }

    private long reportCount(long memberId, long postId) {
        return jdbcTemplate.queryForObject("select count(*) from post_report where member_id = ? and post_id = ?",
                Long.class, memberId, postId);
    }
}
