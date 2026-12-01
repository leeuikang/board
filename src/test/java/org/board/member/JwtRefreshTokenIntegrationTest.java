package org.board.member;

import jakarta.servlet.http.Cookie;
import org.board.global.config.SchedulingIntegrationTest;
import org.board.member.domain.Member;
import org.board.member.domain.RefreshToken;
import org.board.member.repository.MemberRepository;
import org.board.member.repository.RefreshTokenRepository;
import org.board.member.service.RefreshTokenService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.scheduling.config.ScheduledTaskHolder;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class JwtRefreshTokenIntegrationTest {

    private static final Pattern REFRESH_COOKIE = Pattern.compile("refresh_token=([^;]*)");
    private static final Pattern ACCESS_TOKEN = Pattern.compile("\"accessToken\":\"([^\"]+)\"");

    @Autowired
    MockMvc mockMvc;

    @Autowired
    RefreshTokenRepository refreshTokenRepository;

    @Autowired
    MemberRepository memberRepository;

    @Autowired
    RefreshTokenService refreshTokenService;

    @Autowired
    ScheduledTaskHolder scheduledTaskHolder;

    /** 로그인·재발급 응답에서 꺼낸 값. */
    private record Tokens(String accessToken, String refreshToken) {
    }

    private void signUp(String email) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "닉"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
    }

    private Tokens login(String email) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        return tokens(response);
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/auth/refresh").cookie(new Cookie("refresh_token", refreshToken)));
    }

    private static Tokens tokens(MockHttpServletResponse response) throws Exception {
        return new Tokens(find(ACCESS_TOKEN, response.getContentAsString()), find(REFRESH_COOKIE, setCookie(response)));
    }

    private static String setCookie(MockHttpServletResponse response) {
        return String.join("\n", response.getHeaders(HttpHeaders.SET_COOKIE));
    }

    private static String find(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        assertThat(matcher.find()).as("%s in %s", pattern, text).isTrue();
        return matcher.group(1);
    }

    private static String sha256(String raw) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    }

    private ResultActions me(String accessToken) throws Exception {
        return mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
    }

    private static void assertCookieCleared(ResultActions result) {
        assertThat(setCookie(result.andReturn().getResponse())).contains("refresh_token=;").contains("Max-Age=0");
    }

    @Test
    void 로그인하면_리프레시_토큰은_본문이_아닌_HttpOnly_Strict_쿠키로만_내려간다() throws Exception {
        signUp("cookie@refresh.com");

        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "cookie@refresh.com", "password": "password1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn().getResponse();

        assertThat(setCookie(response))
                .startsWith("refresh_token=")
                .contains("HttpOnly", "SameSite=Strict", "Path=/api/auth", "Max-Age=" + 14 * 24 * 3600)
                .doesNotContain("Secure"); // 로컬(HTTP). prod는 JwtProdRefreshCookieTest
    }

    @Test
    void 재발급하면_새_액세스_토큰과_새_리프레시_토큰을_받고_쓴_토큰은_다시_쓸_수_없다() throws Exception {
        signUp("rotate@refresh.com");
        Tokens first = login("rotate@refresh.com");

        ResultActions result = refresh(first.refreshToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist());
        Tokens second = tokens(result.andReturn().getResponse());

        assertThat(second.refreshToken()).isNotEqualTo(first.refreshToken());
        me(second.accessToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("rotate@refresh.com"));
        refresh(first.refreshToken()).andExpect(status().isUnauthorized());
    }

    @Test
    void 회전_직후_유예_시간_안에_옛_토큰이_오면_401만_주고_새_토큰은_유지된다(CapturedOutput output) throws Exception {
        signUp("grace@refresh.com");
        Tokens first = login("grace@refresh.com");
        Tokens rotated = tokens(refresh(first.refreshToken()).andExpect(status().isOk()).andReturn().getResponse());

        assertCookieCleared(refresh(first.refreshToken()).andExpect(status().isUnauthorized()));

        refresh(rotated.refreshToken()).andExpect(status().isOk());
        assertThat(output).doesNotContain("event=REFRESH_TOKEN_REUSE");
    }

    @Test
    void 쿠키가_없거나_모르는_토큰이면_401이고_쿠키를_지운다() throws Exception {
        ResultActions noCookie = mockMvc.perform(post("/api/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));
        assertCookieCleared(noCookie);

        assertCookieCleared(refresh("unknown-token").andExpect(status().isUnauthorized()));
    }

    @Test
    void 만료된_리프레시_토큰이면_401() throws Exception {
        signUp("expired@refresh.com");
        Member member = memberRepository.findByEmail("expired@refresh.com").orElseThrow();
        refreshTokenRepository.save(new RefreshToken(member, sha256("expired-token"), "family-expired",
                Instant.now().minusSeconds(1)));

        refresh("expired-token").andExpect(status().isUnauthorized());
    }

    @Test
    void 로그아웃하면_액세스_토큰_없이도_리프레시_토큰이_폐기되고_쿠키가_지워진다() throws Exception {
        signUp("logout@refresh.com");
        Tokens tokens = login("logout@refresh.com");

        ResultActions logout = mockMvc.perform(post("/api/auth/logout")
                        .cookie(new Cookie("refresh_token", tokens.refreshToken())))
                .andExpect(status().isNoContent());

        assertCookieCleared(logout);
        refresh(tokens.refreshToken()).andExpect(status().isUnauthorized());
    }

    @Test
    void 로그아웃하면_같은_로그인에서_이어진_토큰이_모두_폐기되고_다른_로그인은_유지된다() throws Exception {
        signUp("logout-family@refresh.com");
        Tokens first = login("logout-family@refresh.com");
        Tokens otherDevice = login("logout-family@refresh.com");
        // 같은 쿠키로 재발급이 먼저 끝난 뒤 옛 쿠키로 로그아웃이 온 경우
        Tokens rotated = tokens(refresh(first.refreshToken()).andExpect(status().isOk()).andReturn().getResponse());

        mockMvc.perform(post("/api/auth/logout").cookie(new Cookie("refresh_token", first.refreshToken())))
                .andExpect(status().isNoContent());

        refresh(rotated.refreshToken()).andExpect(status().isUnauthorized());
        refresh(otherDevice.refreshToken()).andExpect(status().isOk());
    }

    @Test
    void 비밀번호를_바꾸면_그_회원의_리프레시_토큰이_모두_폐기된다() throws Exception {
        signUp("password@refresh.com");
        Tokens laptop = login("password@refresh.com");
        Tokens phone = login("password@refresh.com");

        mockMvc.perform(put("/api/members/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + laptop.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "password2"}
                                """))
                .andExpect(status().isNoContent());

        refresh(laptop.refreshToken()).andExpect(status().isUnauthorized());
        refresh(phone.refreshToken()).andExpect(status().isUnauthorized());
    }

    @Test
    void 탈퇴하면_리프레시_토큰으로_재발급할_수_없다() throws Exception {
        signUp("withdraw@refresh.com");
        Tokens tokens = login("withdraw@refresh.com");

        mockMvc.perform(delete("/api/members/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        refresh(tokens.refreshToken()).andExpect(status().isUnauthorized());
    }

    @Test
    void DB에는_리프레시_토큰_원문이_아닌_해시만_저장된다() throws Exception {
        signUp("hash@refresh.com");
        Tokens tokens = login("hash@refresh.com");

        assertThat(refreshTokenRepository.findByTokenHash(tokens.refreshToken())).isEmpty();
        assertThat(refreshTokenRepository.findByTokenHash(sha256(tokens.refreshToken()))).isPresent();
    }

    @Test
    void 같은_리프레시_토큰으로_동시에_재발급하면_한_건만_성공하고_묶음은_폐기되지_않는다() throws Exception {
        signUp("concurrent@refresh.com");
        Tokens tokens = login("concurrent@refresh.com");
        int threads = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                start.await();
                return refresh(tokens.refreshToken()).andReturn().getResponse();
            }));
        }
        start.countDown();
        List<MockHttpServletResponse> responses = new ArrayList<>();
        for (Future<MockHttpServletResponse> future : futures) {
            responses.add(future.get(30, TimeUnit.SECONDS));
        }
        executor.shutdown();

        List<MockHttpServletResponse> succeeded = responses.stream().filter(r -> r.getStatus() == 200).toList();
        assertThat(succeeded).hasSize(1);
        assertThat(responses).allSatisfy(r -> assertThat(r.getStatus()).isIn(200, 401));
        // 늦은 요청은 재사용으로 보지 않으므로, 성공한 요청이 받은 새 토큰은 계속 쓸 수 있다
        refresh(tokens(succeeded.get(0)).refreshToken()).andExpect(status().isOk());
    }

    @Test
    void 만료된_리프레시_토큰은_정리할_때_지워진다() throws Exception {
        signUp("cleanup@refresh.com");
        Member member = memberRepository.findByEmail("cleanup@refresh.com").orElseThrow();
        refreshTokenRepository.save(new RefreshToken(member, sha256("cleanup-expired"), "family-cleanup",
                Instant.now().minusSeconds(1)));
        refreshTokenRepository.save(new RefreshToken(member, sha256("cleanup-live"), "family-cleanup",
                Instant.now().plusSeconds(3600)));

        refreshTokenService.deleteExpired();

        assertThat(refreshTokenRepository.findByTokenHash(sha256("cleanup-expired"))).isEmpty();
        assertThat(refreshTokenRepository.findByTokenHash(sha256("cleanup-live"))).isPresent();
    }

    @Test
    void JWT_모드에서는_리프레시_토큰_정리와_알림_정리가_함께_예약된다() {
        assertThat(SchedulingIntegrationTest.cronTasks(scheduledTaskHolder))
                .containsKeys(SchedulingIntegrationTest.REFRESH_TOKEN_CLEANUP,
                        SchedulingIntegrationTest.NOTIFICATION_CLEANUP);
    }
}
