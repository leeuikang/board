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
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 신고 승인(docs/41) 전체 흐름(세션 모드). 다른 테스트와 DB를 같이 쓰므로 테스트마다 이메일 도메인을 따로 쓴다. */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class ReportResolveIntegrationTest {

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

    private long memberId(String email) {
        return jdbcTemplate.queryForObject("select id from member where email = ?", Long.class, email);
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

    private void reportPost(MockHttpSession session, long postId) throws Exception {
        mockMvc.perform(post("/api/posts/" + postId + "/reports").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"SPAM\"}"))
                .andExpect(status().isNoContent());
    }

    private void reportComment(MockHttpSession session, long commentId) throws Exception {
        mockMvc.perform(post("/api/comments/" + commentId + "/reports").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"ABUSE\"}"))
                .andExpect(status().isNoContent());
    }

    private ResultActions resolvePost(MockHttpSession session, long postId, String body) throws Exception {
        return mockMvc.perform(post("/api/admin/reports/posts/" + postId + "/resolve").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions resolveComment(MockHttpSession session, long commentId, String body) throws Exception {
        return mockMvc.perform(post("/api/admin/reports/comments/" + commentId + "/resolve").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** 대상의 작업 기록을 "action detail"로, 남긴 순서대로. */
    private List<String> auditLogs(long targetId, String targetType) {
        return jdbcTemplate.queryForList("""
                select action || ' ' || coalesce(detail, '') from admin_audit_log
                where target_type = ? and target_id = ? order by id
                """, String.class, targetType, Long.toString(targetId));
    }

    private boolean isSuspended(long memberId) {
        return jdbcTemplate.queryForObject("select suspended from member where id = ?", Boolean.class, memberId);
    }

    @Test
    void 글_신고를_승인하면_글과_신고가_지워지고_작업_기록과_보안_로그에_남는다(CapturedOutput output) throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@resolve-post.com");
        MockHttpSession reporter = signUpAndLogin("reporter@resolve-post.com");
        MockHttpSession reporter2 = signUpAndLogin("reporter2@resolve-post.com");
        MockHttpSession admin = admin("admin@resolve-post.com");
        long adminId = memberId("admin@resolve-post.com");
        long writerId = memberId("writer@resolve-post.com");
        long postId = createPost(writer);
        reportPost(reporter, postId);
        reportPost(reporter2, postId);

        resolvePost(admin, postId, "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedCount").value(2))
                .andExpect(jsonPath("$.suspension").value("NONE"))
                .andExpect(jsonPath("$.suspendedUntil").doesNotExist());

        mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/admin/reports").session(admin).param("size", "100"))
                .andExpect(jsonPath("$.content[?(@.postId == %d)]".formatted(postId), empty()));
        assertThat(jdbcTemplate.queryForObject("select count(*) from post_report where post_id = ?", Long.class, postId))
                .isZero();
        assertThat(isSuspended(writerId)).isFalse();
        assertThat(auditLogs(postId, "POST")).containsExactly("POST_REPORTS_RESOLVED count=2");
        assertThat(output).contains("event=POST_REPORTS_RESOLVED adminId=" + adminId + " postId=" + postId + " count=2");
        // 승인이 삭제를 포함하므로 관리자 삭제로 따로 남기지 않는다
        assertThat(output).doesNotContain("event=ADMIN_DELETE_POST adminId=" + adminId + " postId=" + postId + " ");
    }

    @Test
    void suspendDays를_보내면_작성자를_정지하고_정지도_기록한다(CapturedOutput output) throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@resolve-suspend.com");
        MockHttpSession reporter = signUpAndLogin("reporter@resolve-suspend.com");
        MockHttpSession admin = admin("admin@resolve-suspend.com");
        long adminId = memberId("admin@resolve-suspend.com");
        long writerId = memberId("writer@resolve-suspend.com");
        long postId = createPost(writer);
        reportPost(reporter, postId);

        resolvePost(admin, postId, """
                {"suspendDays": 7, "reason": " 광고 도배 "}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedCount").value(1))
                .andExpect(jsonPath("$.suspension").value("APPLIED"))
                .andExpect(jsonPath("$.suspendedUntil").isString());

        assertThat(isSuspended(writerId)).isTrue();
        String until = mockMvc.perform(get("/api/members/me").session(writer))
                .andReturn().getResponse().getContentAsString()
                .replaceAll(".*\"suspendedUntil\":\"([^\"]+)\".*", "$1");
        assertThat(Instant.parse(until)).isCloseTo(Instant.now().plus(Duration.ofDays(7)), within(Duration.ofMinutes(1)));
        assertThat(jdbcTemplate.queryForObject("select suspension_reason from member where id = ?",
                String.class, writerId)).isEqualTo("광고 도배");
        assertThat(jdbcTemplate.queryForObject("select suspended_by_id from member where id = ?",
                Long.class, writerId)).isEqualTo(adminId);
        mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isNotFound());
        assertThat(auditLogs(writerId, "MEMBER")).singleElement().asString().startsWith("MEMBER_SUSPENDED 20");
        assertThat(auditLogs(postId, "POST")).singleElement().asString()
                .matches("POST_REPORTS_RESOLVED count=1, until=\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ");
        assertThat(output).contains("event=MEMBER_SUSPENDED adminId=" + adminId + " memberId=" + writerId);
        // 정지된 작성자는 글을 쓸 수 없다(docs/21)
        mockMvc.perform(post("/api/posts").session(writer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isForbidden());
    }

    private void suspendByAdminApi(MockHttpSession admin, String email, Integer days) throws Exception {
        String daysJson = days == null ? "" : "\"days\": " + days + ", ";
        mockMvc.perform(put("/api/admin/members/suspension").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"" + email + "\", " + daysJson + "\"reason\": \"기존 사유\"}"))
                .andExpect(status().isNoContent());
    }

    private String suspensionOf(long memberId) {
        return jdbcTemplate.queryForObject(
                "select coalesce(cast(suspended_until as varchar), 'PERMANENT') || ' ' || suspension_reason"
                        + " from member where id = ?", String.class, memberId);
    }

    @Test
    void 이미_같거나_더_긴_정지_중이면_줄이지_않고_더_짧으면_새_기간으로_바꾼다() throws Exception {
        MockHttpSession permanent = signUpAndLogin("permanent@resolve-keep.com");
        MockHttpSession longer = signUpAndLogin("longer@resolve-keep.com");
        MockHttpSession shorter = signUpAndLogin("shorter@resolve-keep.com");
        MockHttpSession reporter = signUpAndLogin("reporter@resolve-keep.com");
        MockHttpSession admin = admin("admin@resolve-keep.com");
        long permanentPost = createPost(permanent);
        long longerPost = createPost(longer);
        long shorterPost = createPost(shorter);
        reportPost(reporter, permanentPost);
        reportPost(reporter, longerPost);
        reportPost(reporter, shorterPost);
        suspendByAdminApi(admin, "permanent@resolve-keep.com", null);
        suspendByAdminApi(admin, "longer@resolve-keep.com", 30);
        suspendByAdminApi(admin, "shorter@resolve-keep.com", 3);
        long permanentId = memberId("permanent@resolve-keep.com");
        long longerId = memberId("longer@resolve-keep.com");
        long shorterId = memberId("shorter@resolve-keep.com");
        String longerBefore = suspensionOf(longerId);
        String body = """
                {"suspendDays": 7, "reason": "새 사유"}
                """;

        resolvePost(admin, permanentPost, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.suspension").value("KEPT"))
                .andExpect(jsonPath("$.suspendedUntil").doesNotExist());
        resolvePost(admin, longerPost, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.suspension").value("KEPT"))
                .andExpect(jsonPath("$.suspendedUntil").isString());
        resolvePost(admin, shorterPost, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.suspension").value("APPLIED"));

        // 글은 모두 지워진다
        mockMvc.perform(get("/api/posts/" + permanentPost)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/posts/" + longerPost)).andExpect(status().isNotFound());
        // 영구·더 긴 정지는 끝 시각과 사유가 그대로이고, 정지 기록(MEMBER_SUSPENDED)도 새로 남지 않는다
        assertThat(suspensionOf(permanentId)).isEqualTo("PERMANENT 기존 사유");
        assertThat(suspensionOf(longerId)).isEqualTo(longerBefore);
        assertThat(auditLogs(permanentId, "MEMBER")).containsExactly("MEMBER_SUSPENDED PERMANENT");
        assertThat(auditLogs(longerId, "MEMBER")).hasSize(1);
        assertThat(auditLogs(permanentPost, "POST")).containsExactly("POST_REPORTS_RESOLVED count=1, kept=PERMANENT");
        assertThat(auditLogs(longerPost, "POST")).singleElement().asString()
                .matches("POST_REPORTS_RESOLVED count=1, kept=\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ");
        // 더 짧은 정지는 새 기간·사유로 바꾼다
        assertThat(suspensionOf(shorterId)).endsWith(" 새 사유");
        assertThat(auditLogs(shorterId, "MEMBER")).hasSize(2);
        assertThat(auditLogs(shorterPost, "POST")).singleElement().asString()
                .startsWith("POST_REPORTS_RESOLVED count=1, until=");
    }

    @Test
    void 관리자_작성자를_정지하려_하면_403이고_삭제도_되돌아간다() throws Exception {
        MockHttpSession writerAdmin = admin("writer@resolve-admin.com");
        MockHttpSession reporter = signUpAndLogin("reporter@resolve-admin.com");
        MockHttpSession admin = admin("admin@resolve-admin.com");
        long postId = createPost(writerAdmin);
        long commentId = createComment(writerAdmin, postId, null);
        reportPost(reporter, postId);
        reportComment(reporter, commentId);

        resolvePost(admin, postId, """
                {"suspendDays": 7, "reason": "사유"}
                """).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("관리자는 정지할 수 없습니다."));
        resolveComment(admin, commentId, """
                {"suspendDays": 7, "reason": "사유"}
                """).andExpect(status().isForbidden());

        mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject("select count(*) from comment where id = ?", Long.class, commentId))
                .isOne();
        assertThat(auditLogs(postId, "POST")).isEmpty();
        assertThat(auditLogs(commentId, "COMMENT")).isEmpty();

        // 정지 없이는 관리자의 글·댓글도 지울 수 있다
        resolveComment(admin, commentId, "{}").andExpect(status().isOk());
        resolvePost(admin, postId, "{}").andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isNotFound());
    }

    @Test
    void 처리되지_않은_신고가_없으면_409다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@resolve-none.com");
        MockHttpSession reporter = signUpAndLogin("reporter@resolve-none.com");
        MockHttpSession admin = admin("admin@resolve-none.com");
        long notReported = createPost(writer);
        long dismissed = createPost(writer);
        long comment = createComment(writer, notReported, null);
        reportPost(reporter, dismissed);
        mockMvc.perform(post("/api/admin/reports/posts/" + dismissed + "/dismiss").session(admin))
                .andExpect(status().isNoContent());

        resolvePost(admin, notReported, "{}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("처리되지 않은 신고가 없습니다."));
        resolvePost(admin, dismissed, "{}").andExpect(status().isConflict());
        resolveComment(admin, comment, "{}").andExpect(status().isConflict());

        mockMvc.perform(get("/api/posts/" + notReported)).andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/" + dismissed)).andExpect(status().isOk());
        assertThat(auditLogs(notReported, "POST")).isEmpty();
    }

    @Test
    void 탈퇴한_작성자는_정지를_건너뛰고_삭제만_한다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@resolve-left.com");
        MockHttpSession reporter = signUpAndLogin("reporter@resolve-left.com");
        MockHttpSession admin = admin("admin@resolve-left.com");
        long writerId = memberId("writer@resolve-left.com");
        long postId = createPost(writer);
        reportPost(reporter, postId);
        mockMvc.perform(delete("/api/members/me").session(writer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\": \"password1\"}"))
                .andExpect(status().isNoContent());

        resolvePost(admin, postId, """
                {"suspendDays": 7, "reason": "사유"}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.suspension").value("SKIPPED_WITHDRAWN"))
                .andExpect(jsonPath("$.suspendedUntil").doesNotExist());

        mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isNotFound());
        assertThat(isSuspended(writerId)).isFalse();
        assertThat(auditLogs(writerId, "MEMBER")).isEmpty();
        assertThat(auditLogs(postId, "POST")).containsExactly("POST_REPORTS_RESOLVED count=1");
    }

    @Test
    void 본문_관리자_여부_없는_대상을_확인한다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@resolve-check.com");
        MockHttpSession reporter = signUpAndLogin("reporter@resolve-check.com");
        MockHttpSession admin = admin("admin@resolve-check.com");
        long postId = createPost(writer);
        reportPost(reporter, postId);

        resolvePost(reporter, postId, "{}").andExpect(status().isForbidden());
        // 관리자가 아니면 함께 보내야 하는 값의 확인보다 403이 먼저다
        resolvePost(reporter, postId, "{\"suspendDays\": 7}").andExpect(status().isForbidden());
        resolvePost(admin, postId, "{\"suspendDays\": 7}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("reason: 정지하려면 사유가 필요합니다."));
        resolvePost(admin, postId, "{\"suspendDays\": 7, \"reason\": \" \"}").andExpect(status().isBadRequest());
        resolvePost(admin, postId, "{\"reason\": \"사유\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("suspendDays: 사유를 보내려면 정지 기간이 필요합니다."));
        resolvePost(admin, 999_999_999, "{}").andExpect(status().isNotFound());
        resolvePost(admin, 999_999_999, "{\"suspendDays\": 7, \"reason\": \"사유\"}").andExpect(status().isNotFound());
        resolveComment(admin, 999_999_999, "{}").andExpect(status().isNotFound());

        mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isOk());
    }

    @Test
    void 답글이_있는_댓글은_삭제_표시되고_신고는_처리되고_목록에서_사라진다(CapturedOutput output) throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@resolve-comment.com");
        MockHttpSession reporter = signUpAndLogin("reporter@resolve-comment.com");
        MockHttpSession admin = admin("admin@resolve-comment.com");
        long adminId = memberId("admin@resolve-comment.com");
        long writerId = memberId("writer@resolve-comment.com");
        long postId = createPost(writer);
        long parent = createComment(writer, postId, null);
        createComment(reporter, postId, parent);
        long single = createComment(writer, postId, null);
        reportComment(reporter, parent);
        reportComment(reporter, single);

        resolveComment(admin, parent, """
                {"suspendDays": 3, "reason": "욕설"}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedCount").value(1))
                .andExpect(jsonPath("$.suspension").value("APPLIED"));
        resolveComment(admin, single, "{}").andExpect(status().isOk());

        assertThat(jdbcTemplate.queryForObject("select deleted_at is not null from comment where id = ?",
                Boolean.class, parent)).isTrue();
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from comment_report where comment_id = ? and dismissed_at is null", Long.class, parent))
                .isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from comment where id = ?", Long.class, single))
                .isZero();
        mockMvc.perform(get("/api/admin/reports/comments").session(admin).param("size", "100"))
                .andExpect(jsonPath("$.content[?(@.commentId == %d)]".formatted(parent), empty()))
                .andExpect(jsonPath("$.content[?(@.commentId == %d)]".formatted(single), empty()));
        // 지우든 삭제 표시하든 글의 댓글 수에서 빠지고 답글 하나만 남는다
        mockMvc.perform(get("/api/posts/" + postId)).andExpect(jsonPath("$.commentCount").value(1));
        assertThat(isSuspended(writerId)).isTrue();
        assertThat(auditLogs(parent, "COMMENT")).singleElement().asString()
                .startsWith("COMMENT_REPORTS_RESOLVED count=1, until=");
        assertThat(auditLogs(single, "COMMENT")).containsExactly("COMMENT_REPORTS_RESOLVED count=1");
        assertThat(output).contains("event=COMMENT_REPORTS_RESOLVED adminId=" + adminId + " commentId=" + parent + " count=1");

        // 삭제 표시된 댓글은 다시 승인할 수 없다
        resolveComment(admin, parent, "{}").andExpect(status().isNotFound());
    }
}
