package org.board.member;

import org.board.global.mail.RecordingMailer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 이메일 변경 요청 제한(docs/32)을 기본 설정(1분에 1번)으로 본다. 1시간 한도는 EmailChangeRateLimiterTest가 본다. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(RecordingMailer.Config.class)
class EmailChangeRateLimitIntegrationTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    RecordingMailer mailer;

    private ResultActions requestChange(MockHttpSession session, String newEmail) throws Exception {
        return mockMvc.perform(post("/api/members/me/email-change").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"newEmail": "%s", "password": "password1"}
                        """.formatted(newEmail)));
    }

    @Test
    void 인증_메일과_따로_세고_일분_안에_다시_요청하면_429와_Retry_After이고_메일이_가지_않는다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "limit@change.com", "password": "password1", "nickname": "닉"}
                                """))
                .andExpect(status().isCreated());
        mailer.awaitVerificationTo("limit@change.com"); // 가입 때 인증 메일이 갔어도 변경 요청은 따로 센다
        MockHttpSession session = (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "limit@change.com", "password": "password1"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession();

        requestChange(session, "limit-first@change.com").andExpect(status().isNoContent());
        String retryAfter = requestChange(session, "limit-second@change.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.message").value("이메일 변경을 너무 자주 요청했습니다. 잠시 후 다시 시도해 주세요."))
                .andReturn().getResponse().getHeader("Retry-After");

        assertThat(Long.parseLong(retryAfter)).isBetween(1L, 60L);
        mailer.awaitEmailChangeTo("limit-first@change.com");
        Thread.sleep(200); // 비동기 발송이 있었다면 도착할 시간
        assertThat(mailer.emailChangesSentTo("limit-second@change.com")).isZero();
    }

    @Test
    void 비밀번호가_틀린_요청은_세지_않는다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "limit-wrong@change.com", "password": "password1", "nickname": "닉"}
                                """))
                .andExpect(status().isCreated());
        MockHttpSession session = (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "limit-wrong@change.com", "password": "password1"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession();
        mockMvc.perform(post("/api/members/me/email-change").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"newEmail": "limit-wrong-new@change.com", "password": "wrong-password"}
                                """))
                .andExpect(status().isBadRequest());

        requestChange(session, "limit-wrong-new@change.com").andExpect(status().isNoContent());
    }
}
