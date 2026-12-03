package org.board.member;

import org.board.global.mail.RecordingMailer;
import org.board.member.domain.Member;
import org.board.member.domain.MemberToken;
import org.board.member.domain.MemberTokenType;
import org.board.member.repository.MemberRepository;
import org.board.member.repository.MemberTokenRepository;
import org.board.member.service.PasswordResetService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 비밀번호 재설정(docs/28), 세션 모드. 메일은 가짜 구현으로 모아 토큰을 꺼낸다.
 * 같은 이메일로 여러 번 요청하는 테스트가 있어 요청 제한은 끈다(제한은 PasswordResetDefaultsIntegrationTest).
 */
@SpringBootTest(properties = {
        "board.password-reset.request-interval=0s",
        "board.password-reset.hourly-limit=1000"
})
@AutoConfigureMockMvc
@Import(RecordingMailer.Config.class)
@ExtendWith(OutputCaptureExtension.class)
class PasswordResetIntegrationTest {

    private static final String INVALID_TOKEN = "token: 잘못되었거나 만료된 링크입니다. 비밀번호 재설정을 다시 요청해 주세요.";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    RecordingMailer mailer;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    MemberTokenRepository memberTokenRepository;
    @Autowired
    PasswordResetService passwordResetService;

    private void signUp(String email) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "닉"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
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

    private ResultActions requestReset(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/password-reset")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s"}
                        """.formatted(email)));
    }

    private ResultActions confirm(String token, String newPassword) throws Exception {
        return mockMvc.perform(post("/api/auth/password-reset/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"token": "%s", "newPassword": "%s"}
                        """.formatted(token, newPassword)));
    }

    /** 요청하고 n번째 메일의 토큰을 꺼낸다. */
    private String requestToken(String email, int n) throws Exception {
        requestReset(email).andExpect(status().isNoContent());
        return mailer.awaitResetTo(email, n).token();
    }

    private String requestToken(String email) throws Exception {
        return requestToken(email, 1);
    }

    private void withdraw(String email) throws Exception {
        mockMvc.perform(delete("/api/members/me").session(loginSession(email))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());
    }

    private static String sha256(String raw) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void 가입된_이메일로_요청하면_링크가_발송되고_없는_이메일과_탈퇴한_회원도_같은_204다(CapturedOutput output)
            throws Exception {
        signUp("send@reset.com");
        signUp("gone@reset.com");
        long sendId = memberRepository.findByEmail("send@reset.com").orElseThrow().getId();
        long goneId = memberRepository.findByEmail("gone@reset.com").orElseThrow().getId();
        withdraw("gone@reset.com");

        requestReset("nobody@reset.com").andExpect(status().isNoContent()).andExpect(jsonPath("$").doesNotExist());
        requestReset("gone@reset.com").andExpect(status().isNoContent());
        requestReset("Send@Reset.com").andExpect(status().isNoContent()); // 이메일은 대소문자를 구분하지 않는다

        RecordingMailer.Sent mail = mailer.awaitResetTo("send@reset.com");
        assertThat(mail.subject()).isEqualTo("[게시판] 비밀번호 재설정");
        assertThat(mail.text()).contains("http://localhost:3000/password-reset?token=").contains("30분");
        assertThat(mail.token()).hasSizeGreaterThanOrEqualTo(43); // 32바이트를 Base64 URL로
        // 메일은 비동기라 "안 갔다"를 메일로 기다려 볼 수 없다. 토큰 저장·요청 로그·발송 이벤트는 같은 자리에서
        // 요청 안에(동기로) 일어나므로, 요청 로그가 가입된 회원의 한 줄뿐이면 다른 두 요청은 메일을 만들지 않았다.
        assertThat(output.toString().split("event=PASSWORD_RESET_REQUESTED", -1)).hasSize(2);
        assertThat(output).contains("event=PASSWORD_RESET_REQUESTED memberId=" + sendId + " ")
                .doesNotContain("event=PASSWORD_RESET_REQUESTED memberId=" + goneId + " ");
        // 탈퇴한 회원에게 메일이 간다면 받는 주소는 익명화된 값이다
        assertThat(mailer.sentTo("withdrawn-" + goneId)).isEmpty();
        assertThat(mailer.sentTo("nobody@reset.com")).isEmpty();
    }

    @Test
    void 토큰으로_바꾸면_새_비밀번호로_로그인되고_이전_세션과_이전_비밀번호는_401이다() throws Exception {
        signUp("change@reset.com");
        MockHttpSession oldSession = loginSession("change@reset.com");
        String token = requestToken("change@reset.com");

        confirm(token, "new-password1").andExpect(status().isNoContent());

        mockMvc.perform(get("/api/members/me").session(oldSession)).andExpect(status().isUnauthorized());
        login("change@reset.com", "password1").andExpect(status().isUnauthorized());
        login("change@reset.com", "new-password1").andExpect(status().isOk());
    }

    @Test
    void 이미_쓴_토큰은_400() throws Exception {
        signUp("used@reset.com");
        String token = requestToken("used@reset.com");
        confirm(token, "new-password1").andExpect(status().isNoContent());

        confirm(token, "other-password1")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(INVALID_TOKEN));
        login("used@reset.com", "new-password1").andExpect(status().isOk());
    }

    @Test
    void 새로_요청하면_이전_토큰은_400이고_새_토큰만_쓸_수_있다() throws Exception {
        signUp("again@reset.com");
        String first = requestToken("again@reset.com", 1);
        String second = requestToken("again@reset.com", 2);

        confirm(first, "new-password1").andExpect(status().isBadRequest());
        confirm(second, "new-password1").andExpect(status().isNoContent());
    }

    @Test
    void 만료된_토큰과_모르는_토큰은_400() throws Exception {
        signUp("expired@reset.com");
        Member member = memberRepository.findByEmail("expired@reset.com").orElseThrow();
        memberTokenRepository.save(new MemberToken(member, MemberTokenType.PASSWORD_RESET, sha256("expired-token"),
                Instant.now().minusSeconds(1)));

        confirm("expired-token", "new-password1")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(INVALID_TOKEN));
        confirm("unknown-token", "new-password1").andExpect(status().isBadRequest());
        login("expired@reset.com", "password1").andExpect(status().isOk());
    }

    @Test
    void 토큰을_받은_뒤_탈퇴했으면_400() throws Exception {
        signUp("withdrawn@reset.com");
        String token = requestToken("withdrawn@reset.com");
        withdraw("withdrawn@reset.com");

        confirm(token, "new-password1").andExpect(status().isBadRequest());
    }

    @Test
    void 요청과_새_비밀번호를_가입과_같게_검증한다() throws Exception {
        requestReset("not-an-email").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("email: 이메일 형식이 올바르지 않습니다."));
        requestReset("").andExpect(status().isBadRequest());

        signUp("valid@reset.com");
        String token = requestToken("valid@reset.com");
        confirm(token, "short").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("newPassword: 비밀번호는 8자 이상 50자 이하여야 합니다."));
        confirm(token, "가".repeat(25)).andExpect(status().isBadRequest()) // 25자 = 75바이트
                .andExpect(jsonPath("$.message").value("newPassword: 비밀번호가 너무 깁니다. (최대 72바이트)"));
        confirm("", "new-password1").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("token: 토큰은 필수입니다."));

        // 검증에 걸린 요청은 토큰을 쓰지 않는다
        confirm(token, "new-password1").andExpect(status().isNoContent());
    }

    @Test
    void 로그인_실패로_막힌_회원도_재설정하면_바로_로그인된다() throws Exception {
        signUp("locked@reset.com");
        for (int i = 0; i < 3; i++) {
            login("locked@reset.com", "wrong-password1").andExpect(status().isUnauthorized());
        }
        login("locked@reset.com", "password1").andExpect(status().isTooManyRequests());

        confirm(requestToken("locked@reset.com"), "new-password1").andExpect(status().isNoContent());

        login("locked@reset.com", "new-password1").andExpect(status().isOk());
    }

    @Test
    void 정지된_회원도_재설정할_수_있다() throws Exception {
        signUp("suspended@reset.com");
        Member member = memberRepository.findByEmail("suspended@reset.com").orElseThrow();
        member.suspend(null, "테스트", null);
        memberRepository.save(member);

        confirm(requestToken("suspended@reset.com"), "new-password1").andExpect(status().isNoContent());

        login("suspended@reset.com", "new-password1").andExpect(status().isOk());
    }

    @Test
    void 같은_토큰으로_동시에_두_번_재설정해도_한_번만_성공하고_500이_아니다() throws Exception {
        signUp("race@reset.com");
        String token = requestToken("race@reset.com");
        int threads = 2;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String password = "race-password" + i;
            results.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                return confirm(token, password).andReturn().getResponse().getStatus();
            }));
        }
        ready.await();
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> result : results) {
            statuses.add(result.get());
        }
        executor.shutdown();

        assertThat(statuses).containsExactlyInAnyOrder(204, 400);
        int succeeded = statuses.get(0) == 204 ? 0 : 1;
        login("race@reset.com", "race-password" + succeeded).andExpect(status().isOk());
    }

    @Test
    void 만료되거나_쓴_토큰은_정리되고_쓸_수_있는_토큰은_남는다() throws Exception {
        signUp("cleanup@reset.com");
        signUp("cleanup2@reset.com");
        String used = requestToken("cleanup@reset.com");
        confirm(used, "new-password1").andExpect(status().isNoContent());
        String usable = requestToken("cleanup2@reset.com");
        Member member = memberRepository.findByEmail("cleanup2@reset.com").orElseThrow();
        memberTokenRepository.save(new MemberToken(member, MemberTokenType.PASSWORD_RESET, sha256("old-expired"),
                Instant.now().minusSeconds(1)));

        passwordResetService.deleteUnusableTokens();

        assertThat(memberTokenRepository.findMemberIdByTokenHashAndType(sha256(used), MemberTokenType.PASSWORD_RESET)).isEmpty();
        assertThat(memberTokenRepository.findMemberIdByTokenHashAndType(sha256("old-expired"), MemberTokenType.PASSWORD_RESET))
                .isEmpty();
        assertThat(memberTokenRepository.findMemberIdByTokenHashAndType(sha256(usable), MemberTokenType.PASSWORD_RESET))
                .isPresent();
    }

    @Test
    void 보안_로그에_요청과_재설정이_회원_id로_남고_토큰과_이메일_원문은_없다(CapturedOutput output) throws Exception {
        signUp("log@reset.com");
        long id = memberRepository.findByEmail("log@reset.com").orElseThrow().getId();

        requestReset("nobody-log@reset.com").andExpect(status().isNoContent());
        String token = requestToken("log@reset.com");
        confirm(token, "new-password1").andExpect(status().isNoContent());

        assertThat(output).contains("event=PASSWORD_RESET_REQUESTED memberId=" + id + " ip=127.0.0.1")
                .contains("event=PASSWORD_RESET memberId=" + id + " ip=127.0.0.1")
                .doesNotContain(token)
                .doesNotContain("log@reset.com")
                .doesNotContain("nobody-log");
        // 가입되지 않은 이메일의 요청은 남기지 않는다(요청 로그는 한 줄뿐)
        assertThat(output.toString().split("event=PASSWORD_RESET_REQUESTED", -1)).hasSize(2);
    }

    @Test
    void 미인증_회원이_재설정하면_이메일도_인증된다(CapturedOutput output) throws Exception {
        signUp("unverified@reset.com");
        long id = memberRepository.findByEmail("unverified@reset.com").orElseThrow().getId();

        confirm(requestToken("unverified@reset.com"), "new-password1").andExpect(status().isNoContent());

        MockHttpSession session = (MockHttpSession) login("unverified@reset.com", "new-password1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailVerified").value(true))
                .andReturn().getRequest().getSession();
        mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated());
        assertThat(output).contains("event=EMAIL_VERIFIED memberId=" + id + " ip=127.0.0.1");
    }
}
