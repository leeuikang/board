package org.board.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.TokenLoginResponse;
import org.board.member.service.JwtTokenService;
import org.board.member.service.RefreshTokenService;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;

/** 액세스 토큰은 응답 본문으로, 리프레시 토큰은 쿠키로만 준다(docs/12). */
public class JwtLoginHandler implements LoginHandler {

    private final JwtTokenService jwtTokenService;
    private final RefreshTokenService refreshTokenService;
    private final RefreshTokenCookies refreshTokenCookies;

    public JwtLoginHandler(JwtTokenService jwtTokenService, RefreshTokenService refreshTokenService,
                           RefreshTokenCookies refreshTokenCookies) {
        this.jwtTokenService = jwtTokenService;
        this.refreshTokenService = refreshTokenService;
        this.refreshTokenCookies = refreshTokenCookies;
    }

    @Override
    public TokenLoginResponse login(Authentication authentication, MemberResponse member,
                                    HttpServletRequest request, HttpServletResponse response) {
        String refreshToken = refreshTokenService.issue(authentication.getName());
        response.addHeader(HttpHeaders.SET_COOKIE, refreshTokenCookies.create(refreshToken));
        return new TokenLoginResponse(jwtTokenService.issue(authentication.getName()), "Bearer", member);
    }
}
