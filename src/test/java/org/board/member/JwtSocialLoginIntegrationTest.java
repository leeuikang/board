package org.board.member;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.board.global.config.FakeSocialProvider;
import org.board.global.mail.RecordingMailer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.board.global.config.FakeSocialProvider.param;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 소셜 로그인(docs/56), JWT 모드: 토큰은 URL에 실리지 않고, 임시 세션은 끝나면 없어진다. */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
@Import({RecordingMailer.Config.class, FakeSocialProvider.Config.class})
class JwtSocialLoginIntegrationTest {

    private static final String PAGE = "http://localhost:3000/social-login";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    FakeSocialProvider provider;

    private MockHttpServletResponse socialLogin(String subject, String email, MockHttpSession session) throws Exception {
        String url = mockMvc.perform(get("/api/auth/oauth2/google").session(session))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        return mockMvc.perform(get("/api/auth/oauth2/google/callback").session(session)
                        .param("code", provider.approve(url, subject, email)).param("state", param(url, "state")))
                .andExpect(status().isFound()).andReturn().getResponse();
    }

    private String signUp(String subject, String email) throws Exception {
        MockHttpSession session = new MockHttpSession();
        MockHttpServletResponse response = socialLogin(subject, email, session);
        assertThat(response.getRedirectedUrl()).isEqualTo(PAGE + "?result=sign_up");
        assertThat(response.getCookie("refresh_token")).isNull();
        MockHttpServletResponse signedUp = mockMvc.perform(post("/api/auth/oauth2/sign-up").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"nickname": "소셜"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.member.email").value(email))
                .andReturn().getResponse();
        assertThat(signedUp.getCookie("refresh_token")).isNotNull();
        assertThat(session.isInvalid()).isTrue();
        return JsonPath.read(signedUp.getContentAsString(), "$.accessToken");
    }

    private void meIsOk(String accessToken, String email) throws Exception {
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void 가입하면_로그인_응답을_받고_다시_로그인하면_재발급을_거쳐_내_정보를_본다() throws Exception {
        meIsOk(signUp("j-1", "jwt@g.com"), "jwt@g.com");

        MockHttpSession session = new MockHttpSession();
        MockHttpServletResponse response = socialLogin("j-1", "jwt@g.com", session);

        assertThat(response.getRedirectedUrl()).isEqualTo(PAGE + "?result=login"); // 주소에 토큰이 없다
        assertThat(response.getContentAsString()).isEmpty();
        assertThat(session.isInvalid()).isTrue();
        Cookie refreshToken = response.getCookie("refresh_token");
        assertThat(refreshToken.isHttpOnly()).isTrue();
        String refreshed = mockMvc.perform(post("/api/auth/refresh").cookie(refreshToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        meIsOk(JsonPath.read(refreshed, "$.accessToken"), "jwt@g.com");
    }

    @Test
    void 토큰으로_로그인한_회원이_연결하고_소셜로_로그인한다() throws Exception {
        String body = """
                {"email": "jlink@my.com", "password": "password1", "nickname": "닉"}
                """;
        mockMvc.perform(post("/api/members").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        String login = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString();
        MockHttpServletResponse linkResponse = mockMvc.perform(post("/api/members/me/social-accounts/google")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + JsonPath.read(login, "$.accessToken"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isOk()).andReturn().getResponse();
        String path = JsonPath.<String>read(linkResponse.getContentAsString(), "$.url").substring("http://localhost".length());

        // 페이지 이동이라 토큰은 실리지 않는다. 연결 주소와 쿠키만으로 회원을 안다
        MockHttpSession session = new MockHttpSession();
        String url = mockMvc.perform(get(path).session(session).cookie(linkResponse.getCookie("social_link")))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        MockHttpServletResponse linked = mockMvc.perform(get("/api/auth/oauth2/google/callback").session(session)
                        .param("code", provider.approve(url, "j-link", "other@g.com")).param("state", param(url, "state")))
                .andReturn().getResponse();
        assertThat(linked.getRedirectedUrl()).isEqualTo(PAGE + "?result=linked");
        assertThat(session.isInvalid()).isTrue();

        assertThat(socialLogin("j-link", "other@g.com", new MockHttpSession()).getRedirectedUrl())
                .isEqualTo(PAGE + "?result=login");
    }

    @Test
    void 실패해도_임시_세션과_토큰이_남지_않는다() throws Exception {
        MockHttpSession session = new MockHttpSession();
        MockHttpServletResponse response = socialLogin("j-none", null, session);

        assertThat(response.getRedirectedUrl()).isEqualTo(PAGE + "?error=email_missing");
        assertThat(response.getCookie("refresh_token")).isNull();
        assertThat(session.isInvalid()).isTrue();
    }
}
