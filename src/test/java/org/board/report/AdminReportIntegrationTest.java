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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 관리자 권한·신고 전체 흐름(세션 모드). 다른 테스트와 DB를 같이 쓰므로 목록은 이 테스트의 글로만 확인한다. */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class AdminReportIntegrationTest {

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

    /** 첫 관리자를 만드는 방법(README): DB에서 직접 역할을 바꾼다. */
    private void setRoleInDb(String email, String role) {
        jdbcTemplate.update("update member set role = ? where email = ?", role, email);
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

    private long createComment(MockHttpSession session, long postId) throws Exception {
        return idOf(mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private static long idOf(String body) {
        return Long.parseLong(body.replaceAll("^\\{\"id\":([0-9]+).*", "$1"));
    }

    private int report(MockHttpSession session, long postId, String reason) throws Exception {
        return mockMvc.perform(post("/api/posts/" + postId + "/reports").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "%s"}
                                """.formatted(reason)))
                .andReturn().getResponse().getStatus();
    }

    private String reportCountOf(long postId) {
        return "$.content[?(@.postId == %d)].reportCount".formatted(postId);
    }

    @Test
    void 기존_회원은_마이그레이션_기본값으로_USER다() {
        jdbcTemplate.update("""
                insert into member (created_at, updated_at, email, password, nickname, credentials_changed_at)
                values (current_timestamp, current_timestamp, 'legacy@admin-it.com', 'x', '옛회원', current_timestamp)
                """);

        assertThat(jdbcTemplate.queryForObject("select role from member where email = 'legacy@admin-it.com'", String.class))
                .isEqualTo("USER");
    }

    @Test
    void 신고하고_관리자가_목록을_보고_글을_지우면_신고도_지워진다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@admin-it.com");
        MockHttpSession reporter = signUpAndLogin("reporter@admin-it.com");
        MockHttpSession reporter2 = signUpAndLogin("reporter2@admin-it.com");
        MockHttpSession admin = signUpAndLogin("admin@admin-it.com");
        setRoleInDb("admin@admin-it.com", "ADMIN");
        long postId = createPost(writer);

        assertThat(report(reporter, postId, "SPAM")).isEqualTo(204);
        assertThat(report(reporter2, postId, "ABUSE")).isEqualTo(204);
        assertThat(report(reporter, postId, "SPAM")).isEqualTo(409);
        assertThat(report(writer, postId, "SPAM")).isEqualTo(400);
        assertThat(report(reporter, 999_999, "SPAM")).isEqualTo(404);

        mockMvc.perform(get("/api/admin/reports").session(reporter)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/reports").session(admin).param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(reportCountOf(postId), contains(2)))
                .andExpect(jsonPath("$.content[?(@.postId == %d)].reasonCounts.SPAM".formatted(postId), contains(1)))
                .andExpect(jsonPath("$.content[?(@.postId == %d)].reasonCounts.ABUSE".formatted(postId), contains(1)));

        mockMvc.perform(delete("/api/posts/" + postId).session(admin)).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/admin/reports").session(admin).param("size", "100"))
                .andExpect(jsonPath(reportCountOf(postId), empty()));
        assertThat(jdbcTemplate.queryForObject("select count(*) from post_report where post_id = ?", Long.class, postId))
                .isZero();
    }

    @Test
    void 기각하면_목록에서_사라지고_다른_회원이_새로_신고하면_다시_올라온다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@dismiss-it.com");
        MockHttpSession reporter = signUpAndLogin("reporter@dismiss-it.com");
        MockHttpSession reporter2 = signUpAndLogin("reporter2@dismiss-it.com");
        MockHttpSession admin = signUpAndLogin("admin@dismiss-it.com");
        setRoleInDb("admin@dismiss-it.com", "ADMIN");
        long postId = createPost(writer);
        report(reporter, postId, "SPAM");

        mockMvc.perform(post("/api/admin/reports/posts/" + postId + "/dismiss").session(reporter))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/reports/posts/" + postId + "/dismiss").session(admin))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/admin/reports/posts/999999/dismiss").session(admin))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/admin/reports").session(admin).param("size", "100"))
                .andExpect(jsonPath(reportCountOf(postId), empty()));
        assertThat(report(reporter, postId, "SPAM")).isEqualTo(409); // 기각 전에 신고한 회원은 다시 못 한다
        assertThat(report(reporter2, postId, "ILLEGAL")).isEqualTo(204);
        mockMvc.perform(get("/api/admin/reports").session(admin).param("size", "100"))
                .andExpect(jsonPath(reportCountOf(postId), contains(1)));
    }

    @Test
    void 관리자는_남의_글_댓글을_지울_수_있지만_고칠_수_없다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@moderate-it.com");
        MockHttpSession admin = signUpAndLogin("admin@moderate-it.com");
        setRoleInDb("admin@moderate-it.com", "ADMIN");
        long postId = createPost(writer);
        long commentId = createComment(writer, postId);

        mockMvc.perform(put("/api/posts/" + postId).session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "바꿈", "content": "바꿈"}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/comments/" + commentId).session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "바꿈"}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/comments/" + commentId).session(admin)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/posts/" + postId + "/comments"))
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(delete("/api/posts/" + postId).session(admin)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isNotFound());
    }

    @Test
    void 승격과_DB에서의_강등은_로그인한_세션의_다음_요청부터_바로_적용되고_API로는_관리자를_강등할_수_없다() throws Exception {
        MockHttpSession admin = signUpAndLogin("admin@role-it.com");
        MockHttpSession user = signUpAndLogin("user@role-it.com");
        setRoleInDb("admin@role-it.com", "ADMIN");

        mockMvc.perform(get("/api/admin/reports").session(user)).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/admin/members/role").session(user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "user@role-it.com", "role": "ADMIN"}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/admin/members/role").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "user@role-it.com", "role": "ADMIN"}
                                """))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/admin/reports").session(user)).andExpect(status().isOk()); // 다시 로그인하지 않아도

        // 관리자끼리는 강등할 수 없다(방금 올린 회원도, 자기 자신도)
        mockMvc.perform(put("/api/admin/members/role").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "user@role-it.com", "role": "USER"}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/admin/members/role").session(user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "admin@role-it.com", "role": "USER"}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/admin/members/role").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "admin@role-it.com", "role": "USER"}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/reports").session(user)).andExpect(status().isOk());
        // 관리자는 탈퇴할 수 없다(관리자가 0명이 되지 않도록)
        mockMvc.perform(delete("/api/members/me").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/admin/members/role").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "nobody@role-it.com", "role": "ADMIN"}
                                """))
                .andExpect(status().isNotFound());

        // DB에서 관리자 권한을 빼면 로그인한 세션의 다음 요청부터 403
        setRoleInDb("admin@role-it.com", "USER");
        mockMvc.perform(get("/api/admin/reports").session(admin)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/reports/posts/1/dismiss").session(admin)).andExpect(status().isForbidden());
    }

    @Test
    void 관리자_삭제_기각_역할_변경이_보안_로그에_남는다(CapturedOutput output) throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@log-admin.com");
        MockHttpSession admin = signUpAndLogin("admin@log-admin.com");
        signUpAndLogin("user@log-admin.com");
        setRoleInDb("admin@log-admin.com", "ADMIN");
        long adminId = memberId("admin@log-admin.com");
        long userId = memberId("user@log-admin.com");
        long deletedPost = createPost(writer);
        long dismissedPost = createPost(writer);
        long commentId = createComment(writer, dismissedPost);
        long ownPost = createPost(admin);

        mockMvc.perform(delete("/api/comments/" + commentId).session(admin)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/posts/" + deletedPost).session(admin)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/posts/" + ownPost).session(admin)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/admin/reports/posts/" + dismissedPost + "/dismiss").session(admin))
                .andExpect(status().isNoContent());
        for (int i = 0; i < 2; i++) { // 두 번째는 바뀌는 것이 없어 로그를 남기지 않는다
            mockMvc.perform(put("/api/admin/members/role").session(admin)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"email": "user@log-admin.com", "role": "ADMIN"}
                                    """))
                    .andExpect(status().isNoContent());
        }

        assertThat(output.getOut().split("event=ROLE_CHANGED", -1)).hasSize(2);
        assertThat(output)
                .contains("event=ADMIN_DELETE_COMMENT adminId=" + adminId + " commentId=" + commentId)
                .contains("event=ADMIN_DELETE_POST adminId=" + adminId + " postId=" + deletedPost)
                .doesNotContain("postId=" + ownPost + " ") // 자기 글 삭제는 관리자 삭제가 아니다
                .contains("event=REPORTS_DISMISSED adminId=" + adminId + " postId=" + dismissedPost + " count=0")
                .contains("event=ROLE_CHANGED adminId=" + adminId + " memberId=" + userId + " role=ADMIN")
                .doesNotContain("신고될 글"); // 지운 글 내용은 남기지 않는다
    }
}
