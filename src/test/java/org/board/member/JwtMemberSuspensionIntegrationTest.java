package org.board.member;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** JWT에는 정지 정보가 없고 요청마다 DB를 보므로, 이미 발급된 토큰에도 정지·해제가 바로 적용된다(docs/21). */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
class JwtMemberSuspensionIntegrationTest {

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
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + body.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");
    }

    private ResultActions writePost(String token) throws Exception {
        return mockMvc.perform(post("/api/posts").header(HttpHeaders.AUTHORIZATION, token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"board": "FREE", "title": "제목", "content": "본문"}
                        """));
    }

    @Test
    void 이미_발급된_토큰에도_정지가_다음_요청부터_적용되고_해제도_바로_풀린다() throws Exception {
        String admin = signUpAndLogin("admin@jwt-suspend.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where email = 'admin@jwt-suspend.com'");
        String user = signUpAndLogin("user@jwt-suspend.com");
        writePost(user).andExpect(status().isCreated());

        mockMvc.perform(put("/api/admin/members/suspension").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "user@jwt-suspend.com", "days": 7, "reason": "도배"}
                                """))
                .andExpect(status().isNoContent());

        writePost(user).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suspended").value(true));

        mockMvc.perform(delete("/api/admin/members/suspension").header(HttpHeaders.AUTHORIZATION, admin)
                        .param("email", "user@jwt-suspend.com"))
                .andExpect(status().isNoContent());
        writePost(user).andExpect(status().isCreated());
    }
}
