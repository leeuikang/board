package org.board.member;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthHardeningIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    private ResultActions signUp(String email) throws Exception {
        return mockMvc.perform(post("/api/members")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "password1", "nickname": "닉"}
                        """.formatted(email)));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, password)));
    }

    @Test
    void 대소문자만_다른_이메일로는_중복_가입할_수_없다() throws Exception {
        signUp("Case@hardening.com").andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("case@hardening.com"));

        signUp("case@hardening.com").andExpect(status().isConflict());
        signUp("CASE@HARDENING.COM").andExpect(status().isConflict());
    }

    @Test
    void 어느_대소문자로든_로그인된다() throws Exception {
        signUp("Mixed@hardening.com").andExpect(status().isCreated());

        login("mixed@hardening.com", "password1").andExpect(status().isOk());
        login("MIXED@hardening.com", "password1").andExpect(status().isOk());
    }

    @Test
    void 연속_실패하면_올바른_비밀번호로도_429이고_대소문자_변형으로_우회할_수_없다() throws Exception {
        signUp("lock@hardening.com").andExpect(status().isCreated());

        for (int i = 0; i < 3; i++) {
            login("lock@hardening.com", "wrong-password").andExpect(status().isUnauthorized());
        }

        login("lock@hardening.com", "password1")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.message").exists());
        login("LOCK@hardening.com", "password1").andExpect(status().isTooManyRequests());
    }

    @Test
    void 기준_횟수_전에_성공하면_실패_횟수가_초기화된다() throws Exception {
        signUp("reset@hardening.com").andExpect(status().isCreated());

        for (int round = 0; round < 2; round++) {
            login("reset@hardening.com", "wrong-password").andExpect(status().isUnauthorized());
            login("reset@hardening.com", "wrong-password").andExpect(status().isUnauthorized());
            login("reset@hardening.com", "password1").andExpect(status().isOk());
        }
    }

    @Test
    void 비밀번호_변경에서_현재_비밀번호를_연속으로_틀리면_변경_탈퇴_로그인_모두_429다() throws Exception {
        signUp("stolen@hardening.com").andExpect(status().isCreated());
        MockHttpSession session = (MockHttpSession) login("stolen@hardening.com", "password1")
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(put("/api/members/me/password").session(session)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"currentPassword": "guess-%d", "newPassword": "newpassword2"}
                                    """.formatted(i)))
                    .andExpect(status().isBadRequest());
        }

        mockMvc.perform(put("/api/members/me/password").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "newpassword2"}
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429));
        mockMvc.perform(delete("/api/members/me").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isTooManyRequests());
        login("stolen@hardening.com", "password1").andExpect(status().isTooManyRequests());
    }

    @Test
    void 비밀번호_변경에_성공하면_실패_횟수가_초기화된다() throws Exception {
        signUp("recover@hardening.com").andExpect(status().isCreated());
        MockHttpSession session = (MockHttpSession) login("recover@hardening.com", "password1")
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(put("/api/members/me/password").session(session)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"currentPassword": "guess-%d", "newPassword": "newpassword2"}
                                    """.formatted(i)))
                    .andExpect(status().isBadRequest());
        }

        mockMvc.perform(put("/api/members/me/password").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "newpassword2"}
                                """))
                .andExpect(status().isNoContent());

        // 초기화되지 않았다면 실패가 4회가 되어 막혔을 것이다
        login("recover@hardening.com", "wrong-password").andExpect(status().isUnauthorized());
        login("recover@hardening.com", "wrong-password").andExpect(status().isUnauthorized());
        login("recover@hardening.com", "newpassword2").andExpect(status().isOk());
    }

    @Test
    void 가입되지_않은_이메일도_같은_방식으로_막힌다() throws Exception {
        for (int i = 0; i < 3; i++) {
            login("nobody@hardening.com", "password1").andExpect(status().isUnauthorized());
        }

        login("nobody@hardening.com", "password1").andExpect(status().isTooManyRequests());
    }
}
