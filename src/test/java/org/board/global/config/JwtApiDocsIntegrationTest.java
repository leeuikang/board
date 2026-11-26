package org.board.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasKey;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** JWT 모드에서도 문서를 로그인 없이 보고, 문서가 안내하는 대로 Bearer 토큰으로 🔒 API를 부를 수 있다(docs/19). */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
class JwtApiDocsIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void JWT_모드에서도_로그인_없이_문서를_보고_토큰_재발급이_공개_API로_담긴다() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths", hasKey("/api/auth/refresh")))
                .andExpect(jsonPath("$.paths['/api/auth/refresh'].post.security").isEmpty());
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        // 로그아웃은 JWT 모드에서도 토큰 없이 204다(문서에 공개로 적음)
        mockMvc.perform(post("/api/auth/logout")).andExpect(status().isNoContent());
        // 문서 경로에 잘못된 토큰이 실려도 공개 경로라 검사하지 않는다(다른 공개 API와 같음)
        mockMvc.perform(get("/v3/api-docs").header("Authorization", "Bearer not-a-token"))
                .andExpect(status().isOk());
    }

    @Test
    void 문서의_jwt_방식대로_Bearer_토큰을_넣으면_자물쇠_API를_부를_수_있다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "docs@jwt-docs.com", "password": "password1", "nickname": "문서"}
                                """))
                .andExpect(status().isCreated());
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "docs@jwt-docs.com", "password": "password1"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = body.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(get("/api/members/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("docs@jwt-docs.com"));
    }
}
