package org.board.member;

import org.board.member.repository.MemberRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 비밀번호 재설정(docs/28)의 기본 설정 그대로: SMTP 설정이 없으면 링크가 로그에 남고, 요청 제한(1분 1번)이 걸리며,
 * 실패한 요청은 세지 않는다. 종료할 때 대기 중인 메일 발송을 기다린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class PasswordResetDefaultsIntegrationTest {

    @Autowired
    MockMvc mockMvc;
    /** 요청 처리 중 DB 실패를 흉내 낸다. 감싸지 않은 메서드는 그대로 동작한다. */
    @MockitoSpyBean
    MemberRepository memberRepository;
    @Autowired
    @Qualifier("applicationTaskExecutor")
    ThreadPoolTaskExecutor applicationTaskExecutor;

    private ResultActions requestReset(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/password-reset")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s"}
                        """.formatted(email)));
    }

    @Test
    void SMTP_설정이_없으면_메일_대신_링크가_로그에_남는다(CapturedOutput output) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "local@defaults.com", "password": "password1", "nickname": "닉"}
                                """))
                .andExpect(status().isCreated());

        requestReset("local@defaults.com").andExpect(status().isNoContent());

        long deadline = System.currentTimeMillis() + 5_000; // 커밋 뒤 별도 스레드에서 남긴다
        while (!output.toString().contains("http://localhost:3000/password-reset?token=")) {
            if (System.currentTimeMillis() > deadline) {
                fail("재설정 링크가 로그에 남지 않았습니다.");
            }
            Thread.sleep(20);
        }
        assertThat(output).contains("SMTP 설정이 없어 메일을 보내지 않고 로그로 남깁니다.");
    }

    @Test
    void 같은_이메일로_1분_안에_다시_요청하면_429와_Retry_After이고_없는_이메일도_똑같이_센다() throws Exception {
        requestReset("limit@defaults.com").andExpect(status().isNoContent());

        requestReset("LIMIT@defaults.com") // 대소문자만 다른 이메일도 같은 이메일로 센다
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.message").value("비밀번호 재설정 메일을 너무 자주 요청했습니다. 잠시 후 다시 시도해 주세요."));
        long retryAfter = Long.parseLong(requestReset("limit@defaults.com").andReturn().getResponse()
                .getHeader(HttpHeaders.RETRY_AFTER));
        assertThat(retryAfter).isBetween(1L, 60L);

        requestReset("other@defaults.com").andExpect(status().isNoContent()); // 이메일마다 따로 센다
    }

    @Test
    void DB_작업이_실패해_500이면_요청_횟수를_되돌려_바로_다시_요청할_수_있다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "rollback@defaults.com", "password": "password1", "nickname": "닉"}
                                """))
                .andExpect(status().isCreated());
        doThrow(new CannotAcquireLockException("lock timeout"))
                .when(memberRepository).findByEmailForUpdate("rollback@defaults.com");

        requestReset("rollback@defaults.com").andExpect(status().isInternalServerError());
        reset(memberRepository); // 감싼 동작을 지워 다시 실제 DB로 간다

        requestReset("rollback@defaults.com").andExpect(status().isNoContent());
        requestReset("rollback@defaults.com").andExpect(status().isTooManyRequests()); // 성공한 요청은 센다
    }

    @Test
    void 종료할_때_대기_중인_메일_발송을_기다린다() {
        assertThat(ReflectionTestUtils.getField(applicationTaskExecutor, "waitForTasksToCompleteOnShutdown"))
                .isEqualTo(true);
        assertThat(ReflectionTestUtils.getField(applicationTaskExecutor, "awaitTerminationMillis"))
                .isEqualTo(15_000L);
    }
}
