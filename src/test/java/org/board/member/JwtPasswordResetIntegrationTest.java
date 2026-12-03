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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 비밀번호 재설정(docs/28), JWT 모드: 재설정하면 이전 액세스 토큰과 리프레시 토큰이 모두 401이다. */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
@Import(RecordingMailer.Config.class)
class JwtPasswordResetIntegrationTest {

    private static final Pattern REFRESH_COOKIE = Pattern.compile("refresh_token=([^;]*)");
    private static final Pattern ACCESS_TOKEN = Pattern.compile("\"accessToken\":\"([^\"]+)\"");

    @Autowired
    MockMvc mockMvc;
    @Autowired
    RecordingMailer mailer;

    private static String find(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        assertThat(matcher.find()).as("%s in %s", pattern, text).isTrue();
        return matcher.group(1);
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, password)));
    }

    @Test
    void 재설정하면_이전_액세스_토큰과_리프레시_토큰은_401이고_새_비밀번호로_로그인된다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "jwt@reset.com", "password": "password1", "nickname": "닉"}
                                """))
                .andExpect(status().isCreated());
        MockHttpServletResponse loggedIn = login("jwt@reset.com", "password1").andExpect(status().isOk())
                .andReturn().getResponse();
        String accessToken = find(ACCESS_TOKEN, loggedIn.getContentAsString());
        String refreshToken = find(REFRESH_COOKIE, String.join("\n", loggedIn.getHeaders(HttpHeaders.SET_COOKIE)));
        // iat는 초 단위라 바꾼 그 초에 발급된 토큰은 걸러지지 않는다(docs/10). 다음 초로 넘어간 뒤 바꾼다.
        Thread.sleep(1100);

        // 공개 경로라 만료되거나 잘못된 액세스 토큰이 실려도 검사하지 않는다
        mockMvc.perform(post("/api/auth/password-reset")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "jwt@reset.com"}
                                """))
                .andExpect(status().isNoContent());
        String token = mailer.awaitResetTo("jwt@reset.com").token();
        mockMvc.perform(post("/api/auth/password-reset/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": "%s", "newPassword": "new-password1"}
                                """.formatted(token)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/refresh").cookie(new Cookie("refresh_token", refreshToken)))
                .andExpect(status().isUnauthorized());
        login("jwt@reset.com", "new-password1").andExpect(status().isOk());
    }
}
