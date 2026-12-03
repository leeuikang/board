package org.board.member;

import org.board.global.mail.RecordingMailer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** JWT에는 인증 여부가 없고 요청마다 DB를 보므로, 이미 발급된 토큰으로도 인증 뒤 바로 쓸 수 있다(docs/29). */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
@Import(RecordingMailer.Config.class)
class JwtEmailVerificationIntegrationTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    RecordingMailer mailer;

    private ResultActions writePost(String token) throws Exception {
        return mockMvc.perform(post("/api/posts").header(HttpHeaders.AUTHORIZATION, token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"board": "FREE", "title": "제목", "content": "본문"}
                        """));
    }

    @Test
    void 미인증이면_403이고_인증하면_같은_액세스_토큰으로_바로_쓸_수_있다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "jwt@verify.com", "password": "password1", "nickname": "회원"}
                                """))
                .andExpect(status().isCreated());
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "jwt@verify.com", "password": "password1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.emailVerified").value(false))
                .andReturn().getResponse().getContentAsString();
        String token = "Bearer " + body.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");

        writePost(token).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("이메일 인증이 필요합니다."));

        // 확인은 로그인 없이(메일 링크를 다른 기기에서 열 수 있음)
        mockMvc.perform(post("/api/auth/email-verification/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": "%s"}
                                """.formatted(mailer.awaitVerificationTo("jwt@verify.com").token())))
                .andExpect(status().isNoContent());

        writePost(token).andExpect(status().isCreated());
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(jsonPath("$.emailVerified").value(true));
    }
}
