package org.board.member.controller;

import org.springframework.http.ResponseCookie;

import java.time.Duration;

/**
 * 리프레시 토큰 쿠키(docs/12). {@code HttpOnly}로 스크립트에서 읽을 수 없고, {@code SameSite=Strict}라 다른 사이트에서
 * 시작한 요청에는 실리지 않으며, {@code Path=/api/auth}라 재발급·로그아웃에만 실린다.
 * {@code Secure}는 세션 쿠키와 같은 설정({@code server.servlet.session.cookie.secure})을 따른다.
 */
public class RefreshTokenCookies {

    public static final String NAME = "refresh_token";
    private static final String PATH = "/api/auth";

    private final Duration maxAge;
    private final boolean secure;

    public RefreshTokenCookies(Duration maxAge, boolean secure) {
        this.maxAge = maxAge;
        this.secure = secure;
    }

    public String create(String refreshToken) {
        return build(refreshToken, maxAge);
    }

    public String clear() {
        return build("", Duration.ZERO);
    }

    private String build(String value, Duration age) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path(PATH)
                .maxAge(age)
                .build()
                .toString();
    }
}
