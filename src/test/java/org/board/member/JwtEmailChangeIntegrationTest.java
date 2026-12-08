package org.board.member;

import jakarta.servlet.http.Cookie;
import org.board.global.mail.RecordingMailer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 이메일 변경(docs/32), JWT 모드: 바꾸면 이전 액세스 토큰과 리프레시 토큰이 모두 401이고 새 이메일로만 로그인된다. */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
@Import(RecordingMailer.Config.class)
class JwtEmailChangeIntegrationTest {

    private static final Pattern REFRESH_COOKIE = Pattern.compile("refresh_token=([^;]*)");
    private static final Pattern ACCESS_TOKEN = Pattern.compile("\"accessToken\":\"([^\"]+)\"");

    @Autowired
    MockMvc mockMvc;
    @Autowired
    RecordingMailer mailer;
    @Autowired
    JdbcTemplate jdbcTemplate;

    private static String find(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        assertThat(matcher.find()).as("%s in %s", pattern, text).isTrue();
        return matcher.group(1);
    }

    private ResultActions login(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "password1"}
                        """.formatted(email)));
    }

    @Test
    void 바꾸면_이전_액세스_토큰과_리프레시_토큰은_401이고_새_이메일로만_로그인된다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "jwt-old@change.com", "password": "password1", "nickname": "닉"}
                                """))
                .andExpect(status().isCreated());
        MockHttpServletResponse loggedIn = login("jwt-old@change.com").andExpect(status().isOk())
                .andReturn().getResponse();
        String accessToken = find(ACCESS_TOKEN, loggedIn.getContentAsString());
        String refreshToken = find(REFRESH_COOKIE, String.join("\n", loggedIn.getHeaders(HttpHeaders.SET_COOKIE)));

        mockMvc.perform(post("/api/members/me/email-change")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"newEmail": "jwt-new@change.com", "password": "password1"}
                                """))
                .andExpect(status().isNoContent());
        String token = mailer.awaitEmailChangeTo("jwt-new@change.com").token();
        // 공개 경로라 액세스 토큰 없이 부른다(메일 링크를 다른 기기에서 열 수 있다)
        mockMvc.perform(post("/api/auth/email-change/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": "%s"}
                                """.formatted(token)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/refresh").cookie(new Cookie("refresh_token", refreshToken)))
                .andExpect(status().isUnauthorized());
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from refresh_token t join member m on t.member_id = m.id "
                        + "where m.email = ? and t.revoked_at is null", Integer.class, "jwt-new@change.com"))
                .isZero();
        login("jwt-old@change.com").andExpect(status().isUnauthorized());
        String newAccessToken = find(ACCESS_TOKEN,
                login("jwt-new@change.com").andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + newAccessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("jwt-new@change.com"));
    }
}
