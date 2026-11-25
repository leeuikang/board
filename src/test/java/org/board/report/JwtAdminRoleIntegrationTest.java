package org.board.report;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** JWT에는 권한이 없고 서비스가 DB의 현재 역할을 보므로, 발급된 토큰 그대로 역할 변경이 바로 적용된다. */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
class JwtAdminRoleIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private String signUpAndLogin(String email) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "회원"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + body.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");
    }

    @Test
    void 관리자_권한을_DB에서_빼면_같은_토큰의_다음_요청부터_403이다() throws Exception {
        String token = signUpAndLogin("admin@jwt-role.com");

        mockMvc.perform(get("/api/admin/reports").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isForbidden());

        jdbcTemplate.update("update member set role = 'ADMIN' where email = 'admin@jwt-role.com'");
        mockMvc.perform(get("/api/admin/reports").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk());

        jdbcTemplate.update("update member set role = 'USER' where email = 'admin@jwt-role.com'");
        mockMvc.perform(get("/api/admin/reports").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/reports/posts/1/dismiss").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isForbidden());
    }
}
