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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 이메일 변경(docs/32), 세션 모드. 메일은 가짜 구현으로 모아 토큰을 꺼낸다.
 * 한 회원이 여러 번 요청하는 테스트가 있어 요청 제한은 끈다(제한은 EmailChangeRateLimitIntegrationTest).
 */
@SpringBootTest(properties = {
        "board.email-change.request-interval=0s",
        "board.email-change.hourly-limit=1000"
})
@AutoConfigureMockMvc
@Import(RecordingMailer.Config.class)
@ExtendWith(OutputCaptureExtension.class)
class EmailChangeIntegrationTest {

    private static final String INVALID_TOKEN = "token: 잘못되었거나 만료된 링크입니다. 이메일 변경을 다시 요청해 주세요.";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    RecordingMailer mailer;
    @Autowired
    JdbcTemplate jdbcTemplate;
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

    private ResultActions login(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "password1"}
                        """.formatted(email)));
    }

    private MockHttpSession session(String email) throws Exception {
        return (MockHttpSession) login(email).andExpect(status().isOk()).andReturn().getRequest().getSession();
    }

    /** 인증된 회원으로 가입하고 로그인한다. */
    private MockHttpSession member(String email) throws Exception {
        signUp(email);
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        return session(email);
    }

    private ResultActions requestChange(MockHttpSession session, String newEmail, String password) throws Exception {
        return mockMvc.perform(post("/api/members/me/email-change").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"newEmail": "%s", "password": "%s"}
                        """.formatted(newEmail, password)));
    }

    private ResultActions requestChange(MockHttpSession session, String newEmail) throws Exception {
        return requestChange(session, newEmail, "password1");
    }

    private ResultActions confirm(String token) throws Exception {
        return mockMvc.perform(post("/api/auth/email-change/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"token": "%s"}
                        """.formatted(token)));
    }

    private static String sha256(String raw) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    }

    private boolean emailExists(String email) {
        return memberRepository.findByEmail(email).isPresent();
    }

    @Test
    void 요청하면_새_이메일로_링크가_가고_확인하면_이메일이_바뀌어_새_이메일로만_로그인된다() throws Exception {
        MockHttpSession session = member("old@change.com");
        long id = memberRepository.findByEmail("old@change.com").orElseThrow().getId();

        requestChange(session, "New@Change.com").andExpect(status().isNoContent());

        RecordingMailer.Sent mail = mailer.awaitEmailChangeTo("new@change.com"); // 소문자로 맞춰 보낸다
        assertThat(mail.subject()).isEqualTo("[게시판] 이메일 변경 확인");
        assertThat(mail.text()).contains("http://localhost:3000/email-change?token=").contains("24시간");
        // 확인하기 전에는 그대로다
        mockMvc.perform(get("/api/members/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("old@change.com"));

        confirm(mail.token()).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/members/me").session(session)).andExpect(status().isUnauthorized());
        login("old@change.com").andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me").session(session("new@change.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.email").value("new@change.com"))
                .andExpect(jsonPath("$.emailVerified").value(true));
    }

    @Test
    void 바뀌면_이전_이메일로_알림이_가고_새_이메일은_적지_않는다() throws Exception {
        MockHttpSession session = member("notice-old@change.com");
        requestChange(session, "notice-new@change.com").andExpect(status().isNoContent());

        confirm(mailer.awaitEmailChangeTo("notice-new@change.com").token()).andExpect(status().isNoContent());

        RecordingMailer.Sent notice = mailer.awaitEmailChangedNoticeTo("notice-old@change.com");
        assertThat(notice.text()).contains("바뀌었습니다").doesNotContain("notice-new@change.com");
    }

    @Test
    void 미인증_회원도_바꿀_수_있고_바꾸면_인증된다() throws Exception {
        signUp("typo@change.con");
        requestChange(session("typo@change.con"), "fixed@change.com").andExpect(status().isNoContent());

        confirm(mailer.awaitEmailChangeTo("fixed@change.com").token()).andExpect(status().isNoContent());

        assertThat(memberRepository.findByEmail("fixed@change.com").orElseThrow().isEmailVerified()).isTrue();
        // 인증한 적 없는 이전 이메일은 주인이 확인되지 않았으므로 알림을 보내지 않는다
        Thread.sleep(200); // 비동기 발송이 있었다면 도착할 시간
        assertThat(mailer.sentTo("typo@change.con")).noneMatch(m -> m.subject().equals("[게시판] 이메일이 바뀌었습니다"));
    }

    @Test
    void 현재_비밀번호가_틀리면_400이고_메일이_가지_않는다() throws Exception {
        MockHttpSession session = member("wrong@change.com");

        requestChange(session, "wrong-new@change.com", "not-my-password")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("현재 비밀번호가 올바르지 않습니다."));

        Thread.sleep(200); // 비동기 발송이 있었다면 도착할 시간
        assertThat(mailer.emailChangesSentTo("wrong-new@change.com")).isZero();
    }

    @Test
    void 지금_이메일과_같으면_대소문자가_달라도_400() throws Exception {
        MockHttpSession session = member("same@change.com");

        requestChange(session, "SAME@change.com")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("newEmail: 지금 이메일과 같습니다."));
    }

    @Test
    void 이미_가입된_이메일은_409() throws Exception {
        signUp("taken@change.com");
        MockHttpSession session = member("taker@change.com");

        requestChange(session, "Taken@change.com")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이미 가입된 이메일입니다."));
    }

    @Test
    void 정지_중에_탈퇴한_이메일은_403() throws Exception {
        MockHttpSession gone = member("gone-suspended@change.com");
        jdbcTemplate.update("update member set suspended = true where email = ?", "gone-suspended@change.com");
        mockMvc.perform(delete("/api/members/me").session(gone)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());
        MockHttpSession session = member("other@change.com");

        requestChange(session, "gone-suspended@change.com")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("정지 중에 탈퇴한 이메일은 정지가 끝날 때까지 쓸 수 없습니다. (영구 정지)"));
    }

    @Test
    void 요청_뒤에_그_이메일로_가입해_정지_중에_탈퇴했으면_확인도_403이고_토큰은_남는다() throws Exception {
        MockHttpSession session = member("early@change.com");
        requestChange(session, "later-gone@change.com").andExpect(status().isNoContent());
        String token = mailer.awaitEmailChangeTo("later-gone@change.com").token();
        MockHttpSession gone = member("later-gone@change.com");
        jdbcTemplate.update("update member set suspended = true where email = ?", "later-gone@change.com");
        mockMvc.perform(delete("/api/members/me").session(gone)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        confirm(token)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("정지 중에 탈퇴한 이메일은 정지가 끝날 때까지 쓸 수 없습니다. (영구 정지)"));

        // 롤백되어 토큰은 사용 처리되지 않았고, 이메일도 그대로다
        confirm(token).andExpect(status().isForbidden());
        assertThat(emailExists("early@change.com")).isTrue();
        assertThat(emailExists("later-gone@change.com")).isFalse();
    }

    @Test
    void 정지된_회원은_요청도_확인도_403() throws Exception {
        MockHttpSession session = member("suspended@change.com");
        requestChange(session, "suspended-new@change.com").andExpect(status().isNoContent());
        String token = mailer.awaitEmailChangeTo("suspended-new@change.com").token();
        jdbcTemplate.update("update member set suspended = true where email = ?", "suspended@change.com");

        requestChange(session, "suspended-new2@change.com")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("정지된 회원입니다. (영구 정지)"));
        confirm(token).andExpect(status().isForbidden());
        assertThat(emailExists("suspended@change.com")).isTrue();
    }

    @Test
    void 이미_쓴_토큰과_만료된_토큰과_모르는_토큰과_다른_종류의_토큰은_400() throws Exception {
        MockHttpSession session = member("used@change.com");
        requestChange(session, "used-new@change.com").andExpect(status().isNoContent());
        String token = mailer.awaitEmailChangeTo("used-new@change.com").token();
        confirm(token).andExpect(status().isNoContent());

        confirm(token).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(INVALID_TOKEN));

        signUp("expired@change.com");
        Member member = memberRepository.findByEmail("expired@change.com").orElseThrow();
        memberTokenRepository.save(new MemberToken(member, sha256("expired-token"), Instant.now().minusSeconds(1),
                "expired-new@change.com"));
        confirm("expired-token").andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(INVALID_TOKEN));
        memberTokenRepository.save(new MemberToken(member, MemberTokenType.EMAIL_VERIFICATION, sha256("verify-token"),
                Instant.now().plusSeconds(600)));
        confirm("verify-token").andExpect(status().isBadRequest());
        confirm("unknown-token").andExpect(status().isBadRequest());
        assertThat(emailExists("expired@change.com")).isTrue();
    }

    @Test
    void 다시_요청하면_이전_링크는_400이고_새_링크로_바뀐다() throws Exception {
        MockHttpSession session = member("again@change.com");
        requestChange(session, "first@change.com").andExpect(status().isNoContent());
        String first = mailer.awaitEmailChangeTo("first@change.com").token();

        requestChange(session, "second@change.com").andExpect(status().isNoContent());
        String second = mailer.awaitEmailChangeTo("second@change.com").token();

        confirm(first).andExpect(status().isBadRequest());
        confirm(second).andExpect(status().isNoContent());
        assertThat(emailExists("second@change.com")).isTrue();
        assertThat(emailExists("first@change.com")).isFalse();
    }

    @Test
    void 요청과_확인_사이에_그_이메일로_가입하면_409이고_토큰은_남는다() throws Exception {
        MockHttpSession session = member("slow@change.com");
        requestChange(session, "contested@change.com").andExpect(status().isNoContent());
        String token = mailer.awaitEmailChangeTo("contested@change.com").token();
        signUp("contested@change.com");

        confirm(token).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("이미 가입된 이메일입니다."));

        // 롤백되어 토큰은 사용 처리되지 않았다: 다시 열어도 409이고, 이전 로그인도 그대로다
        confirm(token).andExpect(status().isConflict());
        mockMvc.perform(get("/api/members/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("slow@change.com"));
    }

    @Test
    void 토큰을_받은_뒤_탈퇴했으면_400() throws Exception {
        MockHttpSession session = member("withdrawn@change.com");
        requestChange(session, "withdrawn-new@change.com").andExpect(status().isNoContent());
        String token = mailer.awaitEmailChangeTo("withdrawn-new@change.com").token();
        mockMvc.perform(delete("/api/members/me").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        confirm(token).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(INVALID_TOKEN));
        assertThat(emailExists("withdrawn-new@change.com")).isFalse();
    }

    @Test
    void 쓴_변경_토큰은_매일_정리에서_지워진다() throws Exception {
        MockHttpSession session = member("cleanup@change.com");
        requestChange(session, "cleanup-new@change.com").andExpect(status().isNoContent());
        String token = mailer.awaitEmailChangeTo("cleanup-new@change.com").token();
        confirm(token).andExpect(status().isNoContent());

        passwordResetService.deleteUnusableTokens();

        assertThat(memberTokenRepository.findMemberIdByTokenHashAndType(sha256(token), MemberTokenType.EMAIL_CHANGE))
                .isEmpty();
    }

    @Test
    void 보안_로그에_요청과_변경이_회원_id로_남고_이메일과_토큰은_없다(CapturedOutput output) throws Exception {
        MockHttpSession session = member("log@change.com");
        long id = memberRepository.findByEmail("log@change.com").orElseThrow().getId();
        requestChange(session, "log-new@change.com").andExpect(status().isNoContent());
        String token = mailer.awaitEmailChangeTo("log-new@change.com").token();

        confirm(token).andExpect(status().isNoContent());

        assertThat(output).contains("event=EMAIL_CHANGE_REQUESTED memberId=" + id + " ip=127.0.0.1")
                .contains("event=EMAIL_CHANGED memberId=" + id + " ip=127.0.0.1")
                .doesNotContain(token);
        assertThat(output.toString().lines().filter(line -> line.contains("event=EMAIL_CHANGE")))
                .noneMatch(line -> line.contains("log-new@change.com") || line.contains("log@change.com"));
    }

    /** 각 작업을 동시에 시작해 응답 코드를 모은다. */
    private List<Integer> runConcurrently(List<Callable<ResultActions>> tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (var task : tasks) {
            results.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                return task.call().andReturn().getResponse().getStatus();
            }));
        }
        ready.await();
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        try {
            for (Future<Integer> result : results) {
                statuses.add(result.get(30, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }
        return statuses;
    }

    @Test
    void 같은_토큰으로_동시에_확인해도_한_번만_바뀌고_500이_아니다() throws Exception {
        MockHttpSession session = member("race@change.com");
        requestChange(session, "race-new@change.com").andExpect(status().isNoContent());
        String token = mailer.awaitEmailChangeTo("race-new@change.com").token();

        List<Integer> statuses = runConcurrently(List.of(() -> confirm(token), () -> confirm(token)));

        assertThat(statuses).containsExactlyInAnyOrder(204, 400);
        assertThat(emailExists("race-new@change.com")).isTrue();
        assertThat(jdbcTemplate.queryForObject("select count(*) from member_token where token_hash = ? and used_at is not null",
                Integer.class, sha256(token))).isEqualTo(1);
    }

    /** 둘 다 미리 확인(existsByEmail)을 지나면 flush의 unique 위반 → 409 경로를 탄다. 어느 경로를 탈지는 실행마다 다르다. */
    @Test
    void 두_회원이_같은_이메일로_동시에_확인하면_한_명만_바뀌고_다른_쪽은_409다() throws Exception {
        MockHttpSession first = member("race-a@change.com");
        MockHttpSession second = member("race-b@change.com");
        requestChange(first, "race-same@change.com").andExpect(status().isNoContent());
        requestChange(second, "race-same@change.com").andExpect(status().isNoContent());
        String firstToken = mailer.awaitEmailChangeTo("race-same@change.com", 1).token();
        String secondToken = mailer.awaitEmailChangeTo("race-same@change.com", 2).token();

        List<Integer> statuses = runConcurrently(List.of(() -> confirm(firstToken), () -> confirm(secondToken)));

        assertThat(statuses).containsExactlyInAnyOrder(204, 409);
        assertThat(emailExists("race-same@change.com")).isTrue();
        assertThat(emailExists("race-a@change.com") ^ emailExists("race-b@change.com")).isTrue();
    }

    @Test
    void 바꾸면_이전_이메일로_간_비밀번호_재설정_링크는_400이다() throws Exception {
        MockHttpSession session = member("reset-old@change.com");
        mockMvc.perform(post("/api/auth/password-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "reset-old@change.com"}
                                """))
                .andExpect(status().isNoContent());
        String resetToken = mailer.awaitResetTo("reset-old@change.com").token();
        requestChange(session, "reset-new@change.com").andExpect(status().isNoContent());

        confirm(mailer.awaitEmailChangeTo("reset-new@change.com").token()).andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/password-reset/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": "%s", "newPassword": "stolen-password1"}
                                """.formatted(resetToken)))
                .andExpect(status().isBadRequest());
        login("reset-new@change.com").andExpect(status().isOk());
    }

    @Test
    void 다른_회원이_이전_이메일로_바꿔도_이전_세션은_그_회원으로_쓰이지_않고_401이다() throws Exception {
        MockHttpSession a = member("swap-a@change.com");
        requestChange(a, "swap-a2@change.com").andExpect(status().isNoContent());
        confirm(mailer.awaitEmailChangeTo("swap-a2@change.com").token()).andExpect(status().isNoContent());
        MockHttpSession b = member("swap-b@change.com");
        requestChange(b, "swap-a@change.com").andExpect(status().isNoContent());
        confirm(mailer.awaitEmailChangeTo("swap-a@change.com").token()).andExpect(status().isNoContent());

        // a의 세션 이름은 swap-a@change.com(이제 b의 이메일)이지만, 세션이 b의 변경 시각보다 먼저라 401이다
        mockMvc.perform(get("/api/members/me").session(a)).andExpect(status().isUnauthorized());
    }

    @Test
    void 비밀번호를_바꾸면_대기_중인_변경_링크는_400이다() throws Exception {
        MockHttpSession session = member("pw-change@change.com");
        requestChange(session, "pw-change-attacker@change.com").andExpect(status().isNoContent());
        String token = mailer.awaitEmailChangeTo("pw-change-attacker@change.com").token();

        mockMvc.perform(put("/api/members/me/password").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "new-password1"}
                                """))
                .andExpect(status().isNoContent());

        confirm(token).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(INVALID_TOKEN));
        assertThat(emailExists("pw-change@change.com")).isTrue();
        assertThat(emailExists("pw-change-attacker@change.com")).isFalse();
    }

    @Test
    void 비밀번호를_재설정하면_대기_중인_변경_링크는_400이다() throws Exception {
        MockHttpSession session = member("pw-reset@change.com");
        requestChange(session, "pw-reset-attacker@change.com").andExpect(status().isNoContent());
        String token = mailer.awaitEmailChangeTo("pw-reset-attacker@change.com").token();
        mockMvc.perform(post("/api/auth/password-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "pw-reset@change.com"}
                                """))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/auth/password-reset/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": "%s", "newPassword": "new-password1"}
                                """.formatted(mailer.awaitResetTo("pw-reset@change.com").token())))
                .andExpect(status().isNoContent());

        confirm(token).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(INVALID_TOKEN));
        assertThat(emailExists("pw-reset@change.com")).isTrue();
    }
}
