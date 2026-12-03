package org.board.member;

import org.board.global.mail.RecordingMailer;
import org.board.member.repository.MemberRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
// 가입하면 인증 메일(docs/29)이 나가는데, 로컬용 LoggingMailer는 받는 주소를 로그에 남기므로 가짜 구현으로 바꾼다
@Import(RecordingMailer.Config.class)
@ExtendWith(OutputCaptureExtension.class)
class SecurityEventLogIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    MemberRepository memberRepository;

    private void signUp(String email) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "닉"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        MemberFixtures.verifyEmail(jdbcTemplate, email);
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, password)));
    }

    private MockHttpSession loginSession(String email) throws Exception {
        return (MockHttpSession) login(email, "password1").andExpect(status().isOk())
                .andReturn().getRequest().getSession();
    }

    private long memberId(String email) {
        return memberRepository.findByEmail(email).orElseThrow().getId();
    }

    @Test
    void 로그인_성공과_실패는_회원_id로_남는다(CapturedOutput output) throws Exception {
        signUp("login@log.com");
        long id = memberId("login@log.com");

        login("login@log.com", "wrong-password1").andExpect(status().isUnauthorized());
        login("login@log.com", "password1").andExpect(status().isOk());

        assertThat(output).contains("event=LOGIN_FAILURE memberId=" + id + " ip=127.0.0.1")
                .contains("event=LOGIN_SUCCESS memberId=" + id + " ip=127.0.0.1")
                .doesNotContain("login@log.com")
                .doesNotContain("wrong-password1");
    }

    @Test
    void 가입되지_않은_이메일의_실패와_차단은_마스킹한_이메일로_남는다(CapturedOutput output) throws Exception {
        for (int i = 0; i < 3; i++) {
            login("nobody@log.com", "password1").andExpect(status().isUnauthorized());
        }
        login("nobody@log.com", "password1").andExpect(status().isTooManyRequests());

        assertThat(output).contains("event=LOGIN_FAILURE email=n***@log.com")
                .contains("event=LOGIN_BLOCKED email=n***@log.com")
                .doesNotContain("nobody@log.com");
    }

    @Test
    void 비밀번호_변경과_탈퇴가_남고_비밀번호는_남지_않는다(CapturedOutput output) throws Exception {
        signUp("change@log.com");
        long id = memberId("change@log.com");

        mockMvc.perform(put("/api/members/me/password").session(loginSession("change@log.com"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "secret-new-pw9"}
                                """))
                .andExpect(status().isNoContent());
        MockHttpSession session = (MockHttpSession) login("change@log.com", "secret-new-pw9")
                .andExpect(status().isOk()).andReturn().getRequest().getSession();
        mockMvc.perform(delete("/api/members/me").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "secret-new-pw9"}
                                """))
                .andExpect(status().isNoContent());

        assertThat(output).contains("event=PASSWORD_CHANGED memberId=" + id)
                .contains("event=WITHDRAWN memberId=" + id)
                .doesNotContain("secret-new-pw9")
                .doesNotContain("password1");
    }
}
