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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 이메일 인증(docs/29), 세션 모드. 메일은 가짜 구현으로 모아 토큰을 꺼낸다.
 * 다시 받기를 여러 번 하는 테스트가 있어 요청 제한은 끈다(제한은 EmailVerificationRateLimitIntegrationTest).
 */
@SpringBootTest(properties = {
        "board.email-verification.request-interval=0s",
        "board.email-verification.hourly-limit=1000"
})
@AutoConfigureMockMvc
@Import(RecordingMailer.Config.class)
@ExtendWith(OutputCaptureExtension.class)
class EmailVerificationIntegrationTest {

    private static final String NOT_VERIFIED = "이메일 인증이 필요합니다.";
    private static final String INVALID_TOKEN = "token: 잘못되었거나 만료된 링크입니다. 인증 메일을 다시 요청해 주세요.";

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

    private ResultActions signUp(String email) throws Exception {
        return mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "닉"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
    }

    private MockHttpSession login(String email) throws Exception {
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession();
    }

    /** 인증된 회원으로 가입·로그인한다(다른 회원의 글·댓글이 필요한 테스트용). */
    private MockHttpSession verifiedMember(String email) throws Exception {
        signUp(email);
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        return login(email);
    }

    private ResultActions confirm(String token) throws Exception {
        return mockMvc.perform(post("/api/auth/email-verification/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"token": "%s"}
                        """.formatted(token)));
    }

    private ResultActions resend(MockHttpSession session) throws Exception {
        return mockMvc.perform(post("/api/members/me/email-verification").session(session));
    }

    private ResultActions writePost(MockHttpSession session) throws Exception {
        return mockMvc.perform(post("/api/posts").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"board": "FREE", "title": "제목", "content": "본문"}
                        """));
    }

    private long createPost(MockHttpSession session) throws Exception {
        String body = writePost(session).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    private ResultActions writeComment(MockHttpSession session, long postId, Long parentId) throws Exception {
        return mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"content": "댓글", "parentId": %s}
                        """.formatted(parentId)));
    }

    private ResultActions report(MockHttpSession session, String path) throws Exception {
        return mockMvc.perform(post(path).session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reason": "SPAM"}
                        """));
    }

    private static String sha256(String raw) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void 가입하면_인증_메일이_발송되고_응답과_내_정보에_미인증으로_나온다() throws Exception {
        signUp("new@verify.com").andExpect(jsonPath("$.emailVerified").value(false));

        RecordingMailer.Sent mail = mailer.awaitVerificationTo("new@verify.com");
        assertThat(mail.subject()).isEqualTo("[게시판] 이메일 인증");
        assertThat(mail.text()).contains("http://localhost:3000/email-verification?token=").contains("24시간");
        assertThat(mail.token()).hasSizeGreaterThanOrEqualTo(43); // 32바이트를 Base64 URL로
        mockMvc.perform(get("/api/members/me").session(login("new@verify.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailVerified").value(false));
    }

    @Test
    void 미인증_회원의_글_댓글_답글_작성과_신고는_403이고_인증하면_다시_로그인하지_않아도_바로_된다() throws Exception {
        MockHttpSession writer = verifiedMember("writer@verify.com");
        long postId = createPost(writer);
        String commentBody = writeComment(writer, postId, null).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long commentId = Long.parseLong(commentBody.replaceAll(".*\"id\":(\\d+).*", "$1"));
        signUp("pending@verify.com");
        MockHttpSession pending = login("pending@verify.com");

        writePost(pending).andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value(NOT_VERIFIED));
        writeComment(pending, postId, null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(NOT_VERIFIED));
        writeComment(pending, postId, commentId).andExpect(status().isForbidden());
        report(pending, "/api/posts/" + postId + "/reports").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(NOT_VERIFIED));
        report(pending, "/api/comments/" + commentId + "/reports").andExpect(status().isForbidden());

        confirm(mailer.awaitVerificationTo("pending@verify.com").token()).andExpect(status().isNoContent());

        // 같은 세션 그대로: 요청마다 회원 행을 보므로 다시 로그인하지 않아도 된다
        writePost(pending).andExpect(status().isCreated());
        writeComment(pending, postId, null).andExpect(status().isCreated());
        writeComment(pending, postId, commentId).andExpect(status().isCreated());
        report(pending, "/api/posts/" + postId + "/reports").andExpect(status().isNoContent());
        report(pending, "/api/comments/" + commentId + "/reports").andExpect(status().isNoContent());
        mockMvc.perform(get("/api/members/me").session(pending))
                .andExpect(jsonPath("$.emailVerified").value(true));
    }

    @Test
    void 미인증_회원도_읽기_좋아요_스크랩_닉네임_수정_탈퇴는_된다() throws Exception {
        long postId = createPost(verifiedMember("author@verify.com"));
        signUp("reader@verify.com");
        MockHttpSession reader = login("reader@verify.com");

        mockMvc.perform(get("/api/posts/" + postId).session(reader)).andExpect(status().isOk());
        mockMvc.perform(post("/api/posts/" + postId + "/likes").session(reader)).andExpect(status().is2xxSuccessful());
        mockMvc.perform(post("/api/posts/" + postId + "/bookmarks").session(reader)).andExpect(status().is2xxSuccessful());
        mockMvc.perform(patch("/api/members/me").session(reader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nickname": "새닉"}
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/members/me").session(reader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());
    }

    @Test
    void 정지된_미인증_회원에게는_정지가_먼저_보인다() throws Exception {
        signUp("suspended@verify.com");
        jdbcTemplate.update("update member set suspended = true where email = ?", "suspended@verify.com");

        writePost(login("suspended@verify.com"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("정지된 회원입니다. (영구 정지)"));
    }

    @Test
    void 관리자는_인증하지_않아도_쓸_수_있다() throws Exception {
        signUp("admin@verify.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", "admin@verify.com");
        MockHttpSession admin = login("admin@verify.com");

        long postId = createPost(admin);
        writeComment(admin, postId, null).andExpect(status().isCreated());
    }

    @Test
    void 이미_쓴_토큰과_만료된_토큰과_모르는_토큰은_400() throws Exception {
        signUp("used@verify.com");
        String token = mailer.awaitVerificationTo("used@verify.com").token();
        confirm(token).andExpect(status().isNoContent());

        confirm(token).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(INVALID_TOKEN));

        signUp("expired@verify.com");
        Member member = memberRepository.findByEmail("expired@verify.com").orElseThrow();
        memberTokenRepository.save(new MemberToken(member, MemberTokenType.EMAIL_VERIFICATION, sha256("expired-token"),
                Instant.now().minusSeconds(1)));
        confirm("expired-token").andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(INVALID_TOKEN));
        confirm("unknown-token").andExpect(status().isBadRequest());
        assertThat(memberRepository.findByEmail("expired@verify.com").orElseThrow().isEmailVerified()).isFalse();
    }

    @Test
    void 비밀번호_재설정_토큰으로는_인증할_수_없다() throws Exception {
        signUp("cross@verify.com");
        Member member = memberRepository.findByEmail("cross@verify.com").orElseThrow();
        memberTokenRepository.save(new MemberToken(member, MemberTokenType.PASSWORD_RESET, sha256("reset-token"),
                Instant.now().plusSeconds(600)));

        confirm("reset-token").andExpect(status().isBadRequest());
    }

    @Test
    void 다시_받으면_새_메일이_가고_이전_토큰은_400이다() throws Exception {
        signUp("resend@verify.com");
        String first = mailer.awaitVerificationTo("resend@verify.com", 1).token();

        resend(login("resend@verify.com")).andExpect(status().isNoContent());
        String second = mailer.awaitVerificationTo("resend@verify.com", 2).token();

        confirm(first).andExpect(status().isBadRequest());
        confirm(second).andExpect(status().isNoContent());
    }

    @Test
    void 이미_인증했으면_다시_받기는_204이고_메일이_가지_않는다() throws Exception {
        signUp("done@verify.com");
        confirm(mailer.awaitVerificationTo("done@verify.com").token()).andExpect(status().isNoContent());

        resend(login("done@verify.com")).andExpect(status().isNoContent());

        Thread.sleep(200); // 비동기 발송이 있었다면 도착할 시간
        assertThat(mailer.verificationsSentTo("done@verify.com")).isEqualTo(1);
    }

    @Test
    void 토큰을_받은_뒤_탈퇴했으면_400() throws Exception {
        signUp("gone@verify.com");
        String token = mailer.awaitVerificationTo("gone@verify.com").token();
        mockMvc.perform(delete("/api/members/me").session(login("gone@verify.com"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        confirm(token).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(INVALID_TOKEN));
    }

    @Test
    void 쓴_인증_토큰은_매일_정리에서_지워진다() throws Exception {
        signUp("cleanup@verify.com");
        String token = mailer.awaitVerificationTo("cleanup@verify.com").token();
        confirm(token).andExpect(status().isNoContent());

        passwordResetService.deleteUnusableTokens();

        assertThat(memberTokenRepository.findMemberIdByTokenHashAndType(sha256(token), MemberTokenType.EMAIL_VERIFICATION))
                .isEmpty();
    }

    @Test
    void 보안_로그에_인증이_회원_id로_남고_토큰은_없다(CapturedOutput output) throws Exception {
        signUp("log@verify.com");
        long id = memberRepository.findByEmail("log@verify.com").orElseThrow().getId();
        String token = mailer.awaitVerificationTo("log@verify.com").token();

        confirm(token).andExpect(status().isNoContent());

        assertThat(output).contains("event=EMAIL_VERIFIED memberId=" + id + " ip=127.0.0.1")
                .doesNotContain(token);
    }

    @Test
    void 미인증_회원이_공지에_쓰면_게시판_권한보다_인증이_먼저_보인다() throws Exception {
        signUp("notice@verify.com");

        mockMvc.perform(post("/api/posts").session(login("notice@verify.com"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "NOTICE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(NOT_VERIFIED));
    }

    @Test
    void 관리자는_인증하지_않아도_신고할_수_있다() throws Exception {
        long postId = createPost(verifiedMember("reported@verify.com"));
        signUp("admin-report@verify.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", "admin-report@verify.com");

        report(login("admin-report@verify.com"), "/api/posts/" + postId + "/reports").andExpect(status().isNoContent());
    }

    /** 각 작업을 동시에 시작해 응답 코드를 모은다. */
    private List<Integer> runConcurrently(List<java.util.concurrent.Callable<ResultActions>> tasks) throws Exception {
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
    void 같은_토큰으로_동시에_두_번_인증해도_한_번만_성공하고_500이_아니다() throws Exception {
        signUp("race@verify.com");
        String token = mailer.awaitVerificationTo("race@verify.com").token();

        List<Integer> statuses = runConcurrently(List.of(() -> confirm(token), () -> confirm(token)));

        assertThat(statuses).containsExactlyInAnyOrder(204, 400);
        assertThat(memberRepository.findByEmail("race@verify.com").orElseThrow().isEmailVerified()).isTrue();
    }

    @Test
    void 인증과_탈퇴가_동시에_와도_500이_아니고_차례로_처리된다() throws Exception {
        signUp("race-gone@verify.com");
        long id = memberRepository.findByEmail("race-gone@verify.com").orElseThrow().getId();
        String token = mailer.awaitVerificationTo("race-gone@verify.com").token();
        MockHttpSession session = login("race-gone@verify.com");

        List<Integer> statuses = runConcurrently(List.of(
                () -> confirm(token),
                () -> mockMvc.perform(delete("/api/members/me").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))));

        // 인증이 먼저면 204·204, 탈퇴가 먼저면 탈퇴한 회원의 토큰이라 400·204
        assertThat(statuses.get(1)).isEqualTo(204);
        assertThat(statuses.get(0)).isIn(204, 400);
        assertThat(memberRepository.findById(id).orElseThrow().isWithdrawn()).isTrue();
    }

    @Test
    void 이미_인증된_회원이_남은_링크를_눌러도_처음_인증_시각은_그대로다(CapturedOutput output) throws Exception {
        signUp("already@verify.com");
        String token = mailer.awaitVerificationTo("already@verify.com").token();
        jdbcTemplate.update("update member set email_verified_at = timestamp with time zone '2026-01-01 00:00:00+00' "
                + "where email = ?", "already@verify.com");

        confirm(token).andExpect(status().isNoContent());

        assertThat(jdbcTemplate.queryForObject("select email_verified_at from member where email = ?",
                java.time.OffsetDateTime.class, "already@verify.com").toInstant())
                .isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
        long id = memberRepository.findByEmail("already@verify.com").orElseThrow().getId();
        assertThat(output).doesNotContain("event=EMAIL_VERIFIED memberId=" + id + " ");
    }
}
