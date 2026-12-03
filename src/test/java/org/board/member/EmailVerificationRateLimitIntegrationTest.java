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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 다시 받기 제한(docs/29)을 기본 설정(1분에 1번)으로 본다. 1시간 한도는 EmailVerificationRateLimiterTest가 본다. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(RecordingMailer.Config.class)
class EmailVerificationRateLimitIntegrationTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    RecordingMailer mailer;

    @Test
    void 가입_메일도_세므로_가입_직후_다시_받기는_429와_Retry_After이고_메일이_가지_않는다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "limit@verify.com", "password": "password1", "nickname": "닉"}
                                """))
                .andExpect(status().isCreated());
        mailer.awaitVerificationTo("limit@verify.com");
        MockHttpSession session = (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "limit@verify.com", "password": "password1"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession();

        String retryAfter = mockMvc.perform(post("/api/members/me/email-verification").session(session))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.message").value("인증 메일을 너무 자주 요청했습니다. 잠시 후 다시 시도해 주세요."))
                .andReturn().getResponse().getHeader("Retry-After");

        assertThat(Long.parseLong(retryAfter)).isBetween(1L, 60L);
        Thread.sleep(200); // 비동기 발송이 있었다면 도착할 시간
        assertThat(mailer.verificationsSentTo("limit@verify.com")).isEqualTo(1);
    }
}
