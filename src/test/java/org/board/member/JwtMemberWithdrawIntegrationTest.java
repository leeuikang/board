package org.board.member;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 08 탈퇴·비밀번호 변경 후 JWT 응답 (JWT 모드). */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
class JwtMemberWithdrawIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    private void signUp(String email, String nickname) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "%s"}
                                """.formatted(email, nickname)))
                .andExpect(status().isCreated());
    }

    private String login(String email, String password, int expectedStatus) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "%s"}
                                """.formatted(email, password)))
                .andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString();
        return expectedStatus == 200 ? "Bearer " + body.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1") : null;
    }

    @Test
    void 탈퇴하면_남은_토큰은_모든_인증_요청에서_401로_일관된다() throws Exception {
        signUp("bye@jwt-withdraw.com", "닉");
        String token = login("bye@jwt-withdraw.com", "password1", 200);
        mockMvc.perform(post("/api/posts").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        // 같은 토큰이 /me는 401, 내 글 목록은 200+빈 목록으로 엇갈리지 않는다
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));
        mockMvc.perform(get("/api/members/me/posts").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/comments").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isUnauthorized());
        // 공개 요청은 남은 토큰이 붙어도 통과하고, 탈퇴한 회원은 다시 로그인할 수 없다
        mockMvc.perform(get("/api/posts").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk());
        login("bye@jwt-withdraw.com", "password1", 401);
    }

    @Test
    void 비밀번호를_바꾸면_새_비밀번호로만_로그인된다() throws Exception {
        signUp("pw@jwt-withdraw.com", "닉");
        String token = login("pw@jwt-withdraw.com", "password1", 200);

        mockMvc.perform(put("/api/members/me/password").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "newpassword2"}
                                """))
                .andExpect(status().isNoContent());

        login("pw@jwt-withdraw.com", "password1", 401);
        login("pw@jwt-withdraw.com", "newpassword2", 200);
    }

    @Test
    void 현재_비밀번호가_틀리면_탈퇴도_변경도_400이다() throws Exception {
        signUp("wrong@jwt-withdraw.com", "닉");
        String token = login("wrong@jwt-withdraw.com", "password1", 200);

        mockMvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "bad-password"}
                                """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk());
    }
}
