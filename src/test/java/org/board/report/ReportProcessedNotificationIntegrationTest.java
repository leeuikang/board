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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 신고 처리 완료 알림(docs/45): 승인·기각하면 신고한 회원에게 결과 없이 처리 완료만 알린다. 테스트마다 이메일 도메인을 따로 쓴다. */
@SpringBootTest
@AutoConfigureMockMvc
class ReportProcessedNotificationIntegrationTest {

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
                                {"board": "FREE", "title": "신고될 글", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private long createComment(MockHttpSession session, long postId, Long parentId) throws Exception {
        String parent = parentId == null ? "" : ", \"parentId\": " + parentId;
        return idOf(mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\": \"댓글\"" + parent + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private static long idOf(String body) {
        return Long.parseLong(body.replaceAll("^\\{\"id\":([0-9]+).*", "$1"));
    }

    private void report(MockHttpSession session, String url, String reason) throws Exception {
        mockMvc.perform(post(url).session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"" + reason + "\"}"))
                .andExpect(status().isNoContent());
    }

    private void admin(MockHttpSession admin, String url, int expectedStatus) throws Exception {
        mockMvc.perform(post(url).session(admin).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().is(expectedStatus));
    }

    private ResultActions notifications(MockHttpSession session) throws Exception {
        return mockMvc.perform(get("/api/members/me/notifications").session(session)).andExpect(status().isOk());
    }

    private long processedCount(String email) {
        return jdbcTemplate.queryForObject("select count(*) from notification n join member m on n.recipient_id = m.id"
                + " where m.email = ? and n.type = 'REPORT_PROCESSED'", Long.class, email);
    }

    /** 승인·기각 어느 쪽이든 같은 모양: 글·댓글·처리한 관리자 없이 내 신고 정보만. */
    private void assertProcessed(MockHttpSession session, String target, String reason) throws Exception {
        notifications(session)
                .andExpect(jsonPath("$.content[0].type").value("REPORT_PROCESSED"))
                .andExpect(jsonPath("$.content[0].postId").value(nullValue()))
                .andExpect(jsonPath("$.content[0].commentId").value(nullValue()))
                .andExpect(jsonPath("$.content[0].actor").value(nullValue()))
                .andExpect(jsonPath("$.content[0].actorId").value(nullValue()))
                .andExpect(jsonPath("$.content[0].read").value(false))
                .andExpect(jsonPath("$.content[0].report.target").value(target))
                .andExpect(jsonPath("$.content[0].report.reason").value(reason))
                .andExpect(jsonPath("$.content[0].report.reportedAt").value(notNullValue()));
    }

    @Test
    void 글_신고를_승인하면_신고한_회원마다_알림이_생기고_글이_지워져도_남는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@processed-resolve.com");
        MockHttpSession spam = signUpAndLogin("spam@processed-resolve.com");
        MockHttpSession abuse = signUpAndLogin("abuse@processed-resolve.com");
        MockHttpSession admin = admin("admin@processed-resolve.com");
        long postId = createPost(writer);
        report(spam, "/api/posts/" + postId + "/reports", "SPAM");
        report(abuse, "/api/posts/" + postId + "/reports", "ABUSE");

        admin(admin, "/api/admin/reports/posts/" + postId + "/resolve", 200);

        assertProcessed(spam, "POST", "SPAM");
        assertProcessed(abuse, "POST", "ABUSE");
        assertThat(processedCount("writer@processed-resolve.com")).as("작성자에게는 알리지 않는다").isZero();
        assertThat(processedCount("admin@processed-resolve.com")).isZero();
        mockMvc.perform(get("/api/members/me/notifications/unread-count").session(spam))
                .andExpect(jsonPath("$.count").value(1));
    }

    @Test
    void 글_신고를_기각해도_같은_모양이고_글이_남아도_글_id를_담지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@processed-dismiss.com");
        MockHttpSession reporter = signUpAndLogin("reporter@processed-dismiss.com");
        MockHttpSession admin = admin("admin@processed-dismiss.com");
        long postId = createPost(writer);
        report(reporter, "/api/posts/" + postId + "/reports", "SPAM");

        admin(admin, "/api/admin/reports/posts/" + postId + "/dismiss", 204);

        assertProcessed(reporter, "POST", "SPAM");
        // 처리할 신고가 없는 기각은 204지만 알림을 만들지 않는다
        admin(admin, "/api/admin/reports/posts/" + postId + "/dismiss", 204);
        assertThat(processedCount("reporter@processed-dismiss.com")).isOne();
    }

    @Test
    void 이미_기각된_신고를_한_회원은_나중의_승인에서_받지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@processed-again.com");
        MockHttpSession early = signUpAndLogin("early@processed-again.com");
        MockHttpSession late = signUpAndLogin("late@processed-again.com");
        MockHttpSession admin = admin("admin@processed-again.com");
        long postId = createPost(writer);
        report(early, "/api/posts/" + postId + "/reports", "SPAM");
        admin(admin, "/api/admin/reports/posts/" + postId + "/dismiss", 204);
        report(late, "/api/posts/" + postId + "/reports", "ILLEGAL");

        admin(admin, "/api/admin/reports/posts/" + postId + "/resolve", 200);

        assertThat(processedCount("early@processed-again.com")).isOne();
        assertProcessed(late, "POST", "ILLEGAL");
    }

    @Test
    void 댓글_신고의_승인_기각도_COMMENT로_알린다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@processed-comment.com");
        MockHttpSession reporter = signUpAndLogin("reporter@processed-comment.com");
        MockHttpSession admin = admin("admin@processed-comment.com");
        long postId = createPost(writer);
        long deleted = createComment(writer, postId, null);
        long marked = createComment(writer, postId, null);
        createComment(writer, postId, marked); // 답글이 있어 승인하면 삭제 표시로 남는다
        long dismissed = createComment(writer, postId, null);
        report(reporter, "/api/comments/" + deleted + "/reports", "ABUSE");
        report(reporter, "/api/comments/" + marked + "/reports", "SPAM");
        report(reporter, "/api/comments/" + dismissed + "/reports", "ETC\", \"detail\": \"설명");

        admin(admin, "/api/admin/reports/comments/" + deleted + "/resolve", 200);
        assertProcessed(reporter, "COMMENT", "ABUSE");
        admin(admin, "/api/admin/reports/comments/" + marked + "/resolve", 200);
        assertProcessed(reporter, "COMMENT", "SPAM");
        admin(admin, "/api/admin/reports/comments/" + dismissed + "/dismiss", 204);
        assertProcessed(reporter, "COMMENT", "ETC");

        assertThat(processedCount("reporter@processed-comment.com")).isEqualTo(3);
    }

    @Test
    void 이_종류를_끈_회원과_탈퇴한_회원은_받지_않고_설정에는_기본으로_켜져_있다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@processed-off.com");
        MockHttpSession off = signUpAndLogin("off@processed-off.com");
        MockHttpSession leaving = signUpAndLogin("leaving@processed-off.com");
        long leavingId = jdbcTemplate.queryForObject("select id from member where email = ?", Long.class,
                "leaving@processed-off.com"); // 탈퇴하면 이메일이 바뀐다
        MockHttpSession admin = admin("admin@processed-off.com");
        mockMvc.perform(get("/api/members/me/notification-settings").session(off))
                .andExpect(jsonPath("$.REPORT_PROCESSED").value(true));
        mockMvc.perform(patch("/api/members/me/notification-settings").session(off)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"REPORT_PROCESSED\": false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.REPORT_PROCESSED").value(false))
                .andExpect(jsonPath("$.COMMENT").value(true));
        long postId = createPost(writer);
        report(off, "/api/posts/" + postId + "/reports", "SPAM");
        report(leaving, "/api/posts/" + postId + "/reports", "SPAM");
        mockMvc.perform(delete("/api/members/me").session(leaving)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\": \"password1\"}"))
                .andExpect(status().isNoContent());

        admin(admin, "/api/admin/reports/posts/" + postId + "/dismiss", 204);

        assertThat(processedCount("off@processed-off.com")).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from notification where recipient_id = ?"
                + " and type = 'REPORT_PROCESSED'", Long.class, leavingId)).isZero();
    }

    @Test
    void 신고_처리_완료_알림도_읽음_처리와_다른_알림_목록이_그대로_동작한다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@processed-read.com");
        MockHttpSession reporter = signUpAndLogin("reporter@processed-read.com");
        MockHttpSession admin = admin("admin@processed-read.com");
        long postId = createPost(writer);
        createComment(reporter, postId, null); // 작성자는 COMMENT 알림을 받는다
        report(reporter, "/api/posts/" + postId + "/reports", "SPAM");
        admin(admin, "/api/admin/reports/posts/" + postId + "/dismiss", 204);
        long notificationId = jdbcTemplate.queryForObject("select n.id from notification n join member m"
                + " on n.recipient_id = m.id where m.email = ? and n.type = 'REPORT_PROCESSED'", Long.class,
                "reporter@processed-read.com");

        mockMvc.perform(post("/api/notifications/" + notificationId + "/read").session(reporter))
                .andExpect(status().isNoContent());
        notifications(reporter).andExpect(jsonPath("$.content[0].read").value(true));
        notifications(writer)
                .andExpect(jsonPath("$.content[0].type").value("COMMENT"))
                .andExpect(jsonPath("$.content[0].postId").value(postId))
                .andExpect(jsonPath("$.content[0].actor").value("회원"))
                .andExpect(jsonPath("$.content[0].report").value(nullValue()));
    }
}
