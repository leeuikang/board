package org.board.member;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jwt.JWTClaimsSet;
import jakarta.servlet.http.Cookie;
import org.board.global.config.FakeSocialProvider;
import org.board.global.mail.RecordingMailer;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.board.global.config.FakeSocialProvider.param;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 소셜 로그인(docs/56), 세션 모드. 제공자는 {@link FakeSocialProvider}다. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({RecordingMailer.Config.class, FakeSocialProvider.Config.class})
@ExtendWith(OutputCaptureExtension.class)
class SocialLoginIntegrationTest {

    private static final String PAGE = "http://localhost:3000/social-login";
    private static final String LOGIN = PAGE + "?result=login";
    private static final String SIGN_UP = PAGE + "?result=sign_up";
    private static final String LINKED = PAGE + "?result=linked";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    FakeSocialProvider provider;
    @Autowired
    RecordingMailer mailer;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    JdbcTemplate jdbcTemplate;

    private static String error(String code) {
        return PAGE + "?error=" + code;
    }

    private String start(String path, MockHttpSession session, Cookie... cookies) throws Exception {
        var request = get(path).session(session);
        if (cookies.length > 0) {
            request.cookie(cookies);
        }
        return mockMvc.perform(request).andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
    }

    private String callback(String authorizeUrl, String code, MockHttpSession session) throws Exception {
        String providerId = authorizeUrl.startsWith("https://accounts.google.com/") ? "google" : "kakao";
        return mockMvc.perform(get("/api/auth/oauth2/" + providerId + "/callback").session(session)
                        .param("code", code).param("state", param(authorizeUrl, "state")))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
    }

    /** 시작부터 콜백까지. 프론트엔드로 돌아간 주소를 돌려준다. */
    private String socialLogin(String providerId, String subject, String email, MockHttpSession session)
            throws Exception {
        String authorizeUrl = start("/api/auth/oauth2/" + providerId, session);
        return callback(authorizeUrl, provider.approve(authorizeUrl, subject, email), session);
    }

    private ResultActions finishSignUp(MockHttpSession session, String nickname) throws Exception {
        return mockMvc.perform(post("/api/auth/oauth2/sign-up").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"nickname": "%s"}
                        """.formatted(nickname)));
    }

    /** 새 소셜 회원으로 가입하고 로그인된 세션을 돌려준다. */
    private MockHttpSession socialMember(String providerId, String subject, String email) throws Exception {
        MockHttpSession session = new MockHttpSession();
        assertThat(socialLogin(providerId, subject, email, session)).isEqualTo(SIGN_UP);
        finishSignUp(session, "소셜").andExpect(status().isCreated());
        return session;
    }

    private void signUp(String email) throws Exception {
        mockMvc.perform(post("/api/members").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "password1", "nickname": "닉"}
                        """.formatted(email))).andExpect(status().isCreated());
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, password)));
    }

    private MockHttpSession passwordMember(String email) throws Exception {
        signUp(email);
        return (MockHttpSession) login(email, "password1").andExpect(status().isOk())
                .andReturn().getRequest().getSession();
    }

    private ResultActions requestLink(MockHttpSession session, String providerId, String password) throws Exception {
        return mockMvc.perform(post("/api/members/me/social-accounts/" + providerId).session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"password": "%s"}
                        """.formatted(password)));
    }

    private record Link(String path, Cookie cookie) {
    }

    private Link link(MockHttpSession session, String providerId) throws Exception {
        MockHttpServletResponse response = requestLink(session, providerId, "password1")
                .andExpect(status().isOk()).andReturn().getResponse();
        String url = JsonPath.read(response.getContentAsString(), "$.url");
        assertThat(url).startsWith("http://localhost/api/auth/oauth2/" + providerId + "?link=");
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains("HttpOnly", "SameSite=Strict",
                "Path=/api/auth/oauth2", "Max-Age=300");
        return new Link(url.substring("http://localhost".length()), response.getCookie("social_link"));
    }

    private void linkGoogle(MockHttpSession session, String subject) throws Exception {
        Link link = link(session, "google");
        String authorizeUrl = start(link.path(), session, link.cookie());
        assertThat(callback(authorizeUrl, provider.approve(authorizeUrl, subject, subject + "@g.com"), session))
                .isEqualTo(LINKED);
    }

    private ResultActions me(MockHttpSession session) throws Exception {
        return mockMvc.perform(get("/api/members/me").session(session));
    }

    private void resetPassword(String email, String newPassword) throws Exception {
        mockMvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s"}
                        """.formatted(email))).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/auth/password-reset/confirm").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"token": "%s", "newPassword": "%s"}
                        """.formatted(mailer.awaitResetTo(email).token(), newPassword)))
                .andExpect(status().isNoContent());
    }

    private int accountCount(String subject) {
        return jdbcTemplate.queryForObject("select count(*) from social_account where subject = ?", Integer.class, subject);
    }

    @Test
    void 처음이면_닉네임을_받아_가입하고_다시_로그인하면_같은_회원이다() throws Exception {
        MockHttpSession session = new MockHttpSession();
        assertThat(socialLogin("google", "g-first", "First@Gmail.com", session)).isEqualTo(SIGN_UP);
        me(session).andExpect(status().isUnauthorized()); // 닉네임을 정하기 전에는 회원도 로그인도 없다
        assertThat(memberRepository.existsByEmail("first@gmail.com")).isFalse();

        finishSignUp(session, "새회원").andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("first@gmail.com"))
                .andExpect(jsonPath("$.nickname").value("새회원"))
                .andExpect(jsonPath("$.emailVerified").value(true)) // 구글이 인증한 이메일
                .andExpect(jsonPath("$.passwordSet").value(false));
        me(session).andExpect(status().isOk());
        assertThat(mailer.verificationsSentTo("first@gmail.com")).isZero();

        // 제공자의 이메일이 바뀌어도, 우리 쪽 이메일이 바뀌어도 sub로 같은 회원을 찾는다
        long id = memberRepository.findByEmail("first@gmail.com").orElseThrow().getId();
        jdbcTemplate.update("update member set email = 'moved@my.com' where id = ?", id);
        MockHttpSession again = new MockHttpSession();
        assertThat(socialLogin("google", "g-first", "renamed@gmail.com", again)).isEqualTo(LOGIN);
        me(again).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
    }

    @Test
    void 제공자로_state_nonce_PKCE를_보내고_scope는_이메일까지만_요청한다() throws Exception {
        String google = start("/api/auth/oauth2/google", new MockHttpSession());
        assertThat(param(google, "state")).isNotBlank();
        assertThat(param(google, "nonce")).isNotBlank();
        assertThat(param(google, "code_challenge_method")).isEqualTo("S256");
        assertThat(param(google, "scope").split(" ")).containsExactlyInAnyOrder("openid", "email");
        assertThat(param(google, "redirect_uri")).isEqualTo("http://localhost/api/auth/oauth2/google/callback");
        String kakao = start("/api/auth/oauth2/kakao", new MockHttpSession());
        assertThat(kakao).startsWith("https://kauth.kakao.com/oauth/authorize?");
        assertThat(param(kakao, "scope").split(" ")).containsExactlyInAnyOrder("openid", "account_email");
    }

    @Test
    void 카카오로_가입하면_미인증이고_인증_메일을_받는다() throws Exception {
        MockHttpSession session = socialMember("kakao", "k-1", "user@kakao.com");

        me(session).andExpect(jsonPath("$.emailVerified").value(false));
        assertThat(mailer.awaitVerificationTo("user@kakao.com").token()).isNotBlank();
    }

    @Test
    void 구글이_인증하지_않은_이메일이면_미인증으로_가입한다() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String url = start("/api/auth/oauth2/google", session);
        String code = provider.approve(url, "g-unverified", "unverified@g.com", c -> c.claim("email_verified", false), false);
        assertThat(callback(url, code, session)).isEqualTo(SIGN_UP);

        finishSignUp(session, "닉").andExpect(status().isCreated())
                .andExpect(jsonPath("$.emailVerified").value(false));
    }

    @Test
    void state가_다르거나_없거나_시작하지_않은_콜백은_로그인되지_않는다() throws Exception {
        socialMember("google", "g-state", "state@g.com");
        MockHttpSession session = new MockHttpSession();
        String url = start("/api/auth/oauth2/google", session);
        String code = provider.approve(url, "g-state", "state@g.com");

        for (var request : List.of(
                get("/api/auth/oauth2/google/callback").session(session).param("code", code).param("state", "other"),
                get("/api/auth/oauth2/google/callback").session(session).param("code", code),
                get("/api/auth/oauth2/google/callback").session(new MockHttpSession())
                        .param("code", code).param("state", param(url, "state")))) {
            assertThat(mockMvc.perform(request).andReturn().getResponse().getRedirectedUrl()).isEqualTo(error("failed"));
        }
        me(session).andExpect(status().isUnauthorized());
    }

    private void assertRejected(Consumer<JWTClaimsSet.Builder> change, boolean wrongKey) throws Exception {
        MockHttpSession session = new MockHttpSession();
        String url = start("/api/auth/oauth2/google", session);
        String code = provider.approve(url, "g-token", "token@g.com", change, wrongKey);
        assertThat(callback(url, code, session)).isEqualTo(error("failed"));
        me(session).andExpect(status().isUnauthorized());
        finishSignUp(session, "닉").andExpect(status().isBadRequest());
    }

    @Test
    void ID_토큰의_서명_대상_발급자_nonce_만료가_틀리면_로그인되지_않는다() throws Exception {
        assertRejected(c -> { }, true);
        assertRejected(c -> c.audience("someone-else"), false);
        assertRejected(c -> c.issuer("https://evil.example.com"), false);
        assertRejected(c -> c.claim("nonce", "other"), false);
        assertRejected(c -> c.claim("nonce", null), false);
        assertRejected(c -> c.issueTime(new java.util.Date(0)).expirationTime(new java.util.Date(1000)), false);
    }

    @Test
    void 취소와_이메일_없음은_정한_코드로_돌아가고_제공자의_오류_내용은_붙이지_않는다() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String url = start("/api/auth/oauth2/kakao", session);
        mockMvc.perform(get("/api/auth/oauth2/kakao/callback").session(session)
                        .param("error", "access_denied").param("error_description", "User denied")
                        .param("state", param(url, "state")))
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl()).isEqualTo(error("cancelled")));

        assertThat(socialLogin("kakao", "k-noemail", null, session)).isEqualTo(error("email_missing"));
        finishSignUp(session, "닉").andExpect(status().isBadRequest());
    }

    @Test
    void 이미_가입된_이메일이면_로그인도_연결도_되지_않는다() throws Exception {
        signUp("taken@g.com");
        MockHttpSession session = new MockHttpSession();

        assertThat(socialLogin("google", "g-taken", "taken@g.com", session)).isEqualTo(error("email_registered"));
        me(session).andExpect(status().isUnauthorized());
        assertThat(accountCount("g-taken")).isZero();
    }

    @Test
    void 닉네임을_정하는_사이_그_이메일로_가입됐으면_409() throws Exception {
        MockHttpSession session = new MockHttpSession();
        socialLogin("google", "g-late", "late@g.com", session);
        signUp("late@g.com");

        finishSignUp(session, "닉").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이미 가입된 이메일입니다."));
        me(session).andExpect(status().isUnauthorized());
    }

    private void suspendedAndWithdrawn(String email) {
        Member member = memberRepository.save(new Member(email, "pw", "정지"));
        member.suspend(null, "사유", 1L);
        member.withdraw("x");
        memberRepository.save(member);
    }

    @Test
    void 정지_중에_탈퇴한_이메일은_가입할_수_없다() throws Exception {
        suspendedAndWithdrawn("banned@g.com");
        MockHttpSession session = new MockHttpSession();
        assertThat(socialLogin("google", "g-banned", "banned@g.com", session)).isEqualTo(error("sign_up_suspended"));

        MockHttpSession waiting = new MockHttpSession();
        assertThat(socialLogin("google", "g-banned2", "banned2@g.com", waiting)).isEqualTo(SIGN_UP);
        suspendedAndWithdrawn("banned2@g.com"); // 닉네임을 정하는 사이
        finishSignUp(waiting, "닉").andExpect(status().isForbidden());
    }

    @Test
    void 정지된_회원도_소셜_로그인은_된다() throws Exception {
        socialMember("google", "g-susp", "susp@g.com");
        jdbcTemplate.update("update member set suspended = true, suspension_reason = '사유' where email = 'susp@g.com'");
        MockHttpSession session = new MockHttpSession();

        assertThat(socialLogin("google", "g-susp", "susp@g.com", session)).isEqualTo(LOGIN);
        me(session).andExpect(status().isOk()).andExpect(jsonPath("$.suspended").value(true));
    }

    @Test
    void 닉네임이_잘못되면_400이고_다시_보낼_수_있다() throws Exception {
        MockHttpSession session = new MockHttpSession();
        finishSignUp(session, "닉").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("소셜 가입 시간이 지났습니다. 소셜 로그인을 다시 해 주세요."));
        socialLogin("google", "g-nick", "nick@g.com", session);

        finishSignUp(session, " ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("nickname: 닉네임은 필수입니다."));
        finishSignUp(session, "가".repeat(21)).andExpect(status().isBadRequest());
        finishSignUp(session, "닉").andExpect(status().isCreated());
        finishSignUp(session, "닉").andExpect(status().isBadRequest()); // 마친 뒤에는 남지 않는다
    }

    @Test
    void 비밀번호를_재설정하면_정한_것이_되고_소셜_연결은_끊긴다() throws Exception {
        MockHttpSession session = socialMember("google", "g-reset", "reset@g.com");
        mockMvc.perform(delete("/api/members/me/social-accounts/google").session(session))
                .andExpect(status().isConflict()); // 비밀번호가 없어 해제하면 로그인할 방법이 없다

        resetPassword("reset@g.com", "new-password1");

        MockHttpSession loggedIn = (MockHttpSession) login("reset@g.com", "new-password1").andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordSet").value(true)).andReturn().getRequest().getSession();
        mockMvc.perform(get("/api/members/me/social-accounts").session(loggedIn))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        assertThat(socialLogin("google", "g-reset", "reset@g.com", new MockHttpSession()))
                .isEqualTo(error("email_registered"));
    }

    @Test
    void 비밀번호로_가입한_회원이_연결하고_로그인하고_해제한다() throws Exception {
        MockHttpSession session = passwordMember("link@my.com");
        long id = memberRepository.findByEmail("link@my.com").orElseThrow().getId();

        linkGoogle(session, "g-link");

        me(session).andExpect(status().isOk()); // 연결해도 지금 로그인은 그대로다
        mockMvc.perform(get("/api/members/me/social-accounts").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].provider").value("google"))
                .andExpect(jsonPath("$[0].linkedAt").exists());
        MockHttpSession social = new MockHttpSession();
        assertThat(socialLogin("google", "g-link", "whatever@g.com", social)).isEqualTo(LOGIN);
        me(social).andExpect(jsonPath("$.id").value(id)).andExpect(jsonPath("$.passwordSet").value(true));
        requestLink(session, "google", "password1").andExpect(status().isConflict());

        mockMvc.perform(delete("/api/members/me/social-accounts/google").session(session)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/members/me/social-accounts/google").session(session)).andExpect(status().isNotFound());
        assertThat(socialLogin("google", "g-link", "link@my.com", new MockHttpSession()))
                .isEqualTo(error("email_registered"));
    }

    @Test
    void 연결_시작은_비밀번호와_제공자를_확인하고_로그인이_필요하다() throws Exception {
        MockHttpSession session = passwordMember("check@my.com");
        requestLink(session, "naver", "password1").andExpect(status().isNotFound());
        requestLink(session, "google", "").andExpect(status().isBadRequest());
        for (int i = 0; i < 3; i++) {
            requestLink(session, "google", "wrong-password").andExpect(status().isBadRequest());
        }
        requestLink(session, "google", "password1").andExpect(status().isTooManyRequests());

        requestLink(new MockHttpSession(), "google", "password1").andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/social-accounts")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/members/me/social-accounts/google")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/members/me/social-accounts/naver").session(session)).andExpect(status().isNotFound());
    }

    @Test
    void 연결_주소는_한_번만_그리고_요청한_브라우저에서만_쓸_수_있다() throws Exception {
        MockHttpSession session = passwordMember("once@my.com");
        Link link = link(session, "google");

        MockHttpSession other = new MockHttpSession(); // 남에게 주소를 보내도 쿠키가 없으면 열리지 않는다
        assertThat(start(link.path(), other)).isEqualTo(error("link_expired"));
        assertThat(start(link.path(), other, new Cookie("social_link", "guess"))).isEqualTo(error("link_expired"));

        assertThat(start(link.path(), session, link.cookie())).startsWith("https://accounts.google.com/");
        assertThat(start(link.path(), session, link.cookie())).isEqualTo(error("link_expired"));

        Link expired = link(session, "google");
        jdbcTemplate.update("update member_token set expires_at = timestamp '2020-01-01 00:00:00' where type = 'SOCIAL_LINK'");
        assertThat(start(expired.path(), session, expired.cookie())).isEqualTo(error("link_expired"));
    }

    @Test
    void 비밀번호나_이메일을_바꾸면_열지_않은_연결_주소는_쓸_수_없다() throws Exception {
        MockHttpSession session = passwordMember("cancel@my.com");
        Link beforePassword = link(session, "google");
        mockMvc.perform(put("/api/members/me/password").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"currentPassword": "password1", "newPassword": "password2"}
                        """)).andExpect(status().isNoContent());
        assertThat(start(beforePassword.path(), new MockHttpSession(), beforePassword.cookie()))
                .isEqualTo(error("link_expired"));

        MockHttpSession other = passwordMember("cancel2@my.com");
        Link beforeEmail = link(other, "google");
        mockMvc.perform(post("/api/members/me/email-change").session(other).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"newEmail": "cancel3@my.com", "password": "password1"}
                        """)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/auth/email-change/confirm").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"token": "%s"}
                        """.formatted(mailer.awaitEmailChangeTo("cancel3@my.com").token())))
                .andExpect(status().isNoContent());
        assertThat(start(beforeEmail.path(), new MockHttpSession(), beforeEmail.cookie()))
                .isEqualTo(error("link_expired"));
    }

    @Test
    void 다른_회원에게_연결된_계정이나_같은_제공자의_두_번째_계정은_연결되지_않는다() throws Exception {
        socialMember("google", "g-owner", "owner@g.com");
        MockHttpSession session = passwordMember("second@my.com");
        Link link = link(session, "google");
        String url = start(link.path(), session, link.cookie());
        assertThat(callback(url, provider.approve(url, "g-owner", "owner@g.com"), session))
                .isEqualTo(error("account_in_use"));
        me(session).andExpect(jsonPath("$.email").value("second@my.com"));

        // 두 번째 창에서 먼저 연결을 끝낸 뒤 다른 구글 계정으로 돌아온 경우
        Link slow = link(session, "google");
        String slowUrl = start(slow.path(), session, slow.cookie());
        long id = memberRepository.findByEmail("second@my.com").orElseThrow().getId();
        jdbcTemplate.update("insert into social_account (created_at, updated_at, member_id, provider, subject) "
                + "values (current_timestamp, current_timestamp, ?, 'GOOGLE', 'g-other-tab')", id);
        assertThat(callback(slowUrl, provider.approve(slowUrl, "g-slow", "slow@g.com"), session))
                .isEqualTo(error("already_linked"));
    }

    @Test
    void 제공자_화면에_있는_동안_비밀번호를_재설정하면_연결되지_않는다() throws Exception {
        MockHttpSession session = passwordMember("race@my.com");
        Link link = link(session, "google");
        String url = start(link.path(), session, link.cookie());

        resetPassword("race@my.com", "new-password1");

        assertThat(callback(url, provider.approve(url, "g-race", "race@g.com"), session)).isEqualTo(error("link_expired"));
        assertThat(accountCount("g-race")).isZero();
    }

    @Test
    void 탈퇴하면_연결이_지워지고_같은_소셜_계정은_새_회원이_된다() throws Exception {
        MockHttpSession session = passwordMember("leave@my.com");
        linkGoogle(session, "g-leave");
        long oldId = memberRepository.findByEmail("leave@my.com").orElseThrow().getId();
        mockMvc.perform(delete("/api/members/me").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"password": "password1"}
                        """)).andExpect(status().isNoContent());
        assertThat(accountCount("g-leave")).isZero();

        MockHttpSession again = socialMember("google", "g-leave", "leave@my.com");
        long newId = memberRepository.findByEmail("leave@my.com").orElseThrow().getId();
        assertThat(newId).isNotEqualTo(oldId);
        me(again).andExpect(jsonPath("$.id").value(newId));
    }

    @Test
    void 같은_소셜_계정의_첫_가입이_겹쳐도_회원은_하나이고_모두_로그인된다() throws Exception {
        int count = 6;
        List<MockHttpSession> sessions = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            MockHttpSession session = new MockHttpSession();
            // 절반은 그 사이 제공자의 이메일이 바뀐 경우: 이메일이 아니라 소셜 계정의 unique에 걸린다
            assertThat(socialLogin("google", "g-both", i % 2 == 0 ? "both@g.com" : "both2@g.com", session)).isEqualTo(SIGN_UP);
            sessions.add(session);
        }
        ExecutorService executor = Executors.newFixedThreadPool(count);
        try {
            CountDownLatch startAll = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (MockHttpSession session : sessions) {
                results.add(executor.submit(() -> {
                    startAll.await();
                    return finishSignUp(session, "동시").andReturn().getResponse().getStatus();
                }));
            }
            startAll.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get(30, TimeUnit.SECONDS)).isEqualTo(201);
            }
        } finally {
            executor.shutdownNow();
        }
        assertThat(accountCount("g-both")).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("select count(*) from member where email in ('both@g.com', 'both2@g.com')",
                Integer.class)).isEqualTo(1);
        for (MockHttpSession session : sessions) {
            me(session).andExpect(status().isOk());
        }
    }

    private List<String> together(List<Callable<String>> tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch startAll = new CountDownLatch(1);
            List<Future<String>> futures = new ArrayList<>();
            for (Callable<String> task : tasks) {
                futures.add(executor.submit(() -> {
                    startAll.await();
                    return task.call();
                }));
            }
            startAll.countDown();
            List<String> results = new ArrayList<>();
            for (Future<String> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 같은_연결_주소를_동시에_열어도_한_번만_쓰인다() throws Exception {
        MockHttpSession session = passwordMember("open@my.com");
        Link link = link(session, "google");
        Callable<String> open = () -> start(link.path(), new MockHttpSession(), link.cookie());

        List<String> results = together(List.of(open, open, open, open));

        assertThat(results).filteredOn(url -> url.startsWith("https://accounts.google.com/")).hasSize(1);
        assertThat(results).filteredOn(url -> url.equals(error("link_expired"))).hasSize(3);
    }

    @Test
    void 두_회원이_같은_소셜_계정을_동시에_연결하면_한쪽만_연결된다() throws Exception {
        List<Callable<String>> callbacks = new ArrayList<>();
        for (String email : List.of("tie1@my.com", "tie2@my.com")) {
            MockHttpSession session = passwordMember(email);
            Link link = link(session, "google");
            String url = start(link.path(), session, link.cookie());
            String code = provider.approve(url, "g-tie", "tie@g.com");
            callbacks.add(() -> callback(url, code, session));
        }

        assertThat(together(callbacks)).containsExactlyInAnyOrder(LINKED, error("account_in_use"));
        assertThat(accountCount("g-tie")).isEqualTo(1);
    }

    @Test
    void 이벤트는_남고_이메일_식별자_코드_토큰은_로그에_남지_않는다(CapturedOutput output) throws Exception {
        String subject = "sub-" + UUID.randomUUID();
        MockHttpSession session = passwordMember("log@my.com");
        Link link = link(session, "google");
        String url = start(link.path(), session, link.cookie());
        String code = provider.approve(url, subject, "secret-mail@g.com");
        callback(url, code, session);
        socialLogin("google", subject, "secret-mail@g.com", new MockHttpSession());
        mockMvc.perform(delete("/api/members/me/social-accounts/google").session(session));
        // 올바른 state로 꾸민 오류 코드를 보내 로그까지 닿게 한다
        MockHttpSession hostile = new MockHttpSession();
        String hostileUrl = start("/api/auth/oauth2/google", hostile);
        mockMvc.perform(get("/api/auth/oauth2/google/callback").session(hostile)
                .param("error", "bad\nevent=FAKE").param("state", param(hostileUrl, "state")));
        socialMember("google", subject + "-new", "secret-new@g.com");

        long id = memberRepository.findByEmail("log@my.com").orElseThrow().getId();
        assertThat(output).contains("event=SOCIAL_LINKED memberId=" + id + " provider=GOOGLE")
                .contains("event=SOCIAL_LOGIN_SUCCESS memberId=" + id + " provider=GOOGLE")
                .contains("event=SOCIAL_UNLINKED memberId=" + id + " provider=GOOGLE")
                .contains("event=SOCIAL_LOGIN_FAILURE reason=failed detail=bad?event?FAKE ")
                .doesNotContain(subject).doesNotContain("secret-mail@g.com").doesNotContain("secret-new@g.com").doesNotContain(link.cookie().getValue()).doesNotContain(code)
                .doesNotContain(FakeSocialProvider.ACCESS_TOKEN).doesNotContain(param(link.path(), "link"))
                .doesNotContain("\nevent=FAKE");
    }

    @Test
    void 모르는_제공자와_GET이_아닌_시작은_제공자로_보내지_않는다() throws Exception {
        mockMvc.perform(get("/api/auth/oauth2/naver")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("지원하지 않는 소셜 로그인입니다."));
        mockMvc.perform(post("/api/auth/oauth2/google")).andExpect(status().isUnauthorized());
    }
}
