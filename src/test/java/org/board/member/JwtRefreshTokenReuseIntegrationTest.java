package org.board.member;

import jakarta.servlet.http.Cookie;
import org.board.member.repository.MemberRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 재사용 감지. 유예 시간을 0으로 두어, 회전으로 폐기된 토큰이 다시 오면 바로 재사용으로 본다. */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij",
        "board.jwt.refresh-reuse-grace=0s"
})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class JwtRefreshTokenReuseIntegrationTest {

    private static final Pattern REFRESH_COOKIE = Pattern.compile("refresh_token=([^;]*)");

    @Autowired
    MockMvc mockMvc;

    @Autowired
    MemberRepository memberRepository;

    private String login(String email) throws Exception {
        return refreshCookie(mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk()));
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/auth/refresh").cookie(new Cookie("refresh_token", refreshToken)));
    }

    private static String refreshCookie(ResultActions result) {
        String setCookie = String.join("\n", result.andReturn().getResponse().getHeaders(HttpHeaders.SET_COOKIE));
        Matcher matcher = REFRESH_COOKIE.matcher(setCookie);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    @Test
    void 폐기된_토큰을_다시_쓰면_같은_로그인에서_나온_토큰이_모두_폐기된다(CapturedOutput output) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "reuse@refresh.com", "password": "password1", "nickname": "닉"}
                                """))
                .andExpect(status().isCreated());
        String stolen = login("reuse@refresh.com");
        String otherDevice = login("reuse@refresh.com"); // 다른 로그인(다른 묶음)
        String rotated = refreshCookie(refresh(stolen).andExpect(status().isOk()));

        String cleared = refreshCookie(refresh(stolen).andExpect(status().isUnauthorized()));

        assertThat(cleared).isEmpty();
        refresh(rotated).andExpect(status().isUnauthorized());
        refresh(otherDevice).andExpect(status().isOk());
        long memberId = memberRepository.findByEmail("reuse@refresh.com").orElseThrow().getId();
        assertThat(output).contains("event=REFRESH_TOKEN_REUSE memberId=" + memberId);
    }
}
