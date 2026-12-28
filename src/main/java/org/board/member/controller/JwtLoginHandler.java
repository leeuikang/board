package org.board.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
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

    /** 로그인 상태는 토큰에 있으므로 세션을 남기지 않는다. */
    @Override
    public void endTemporarySession(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            try {
                session.invalidate();
            } catch (IllegalStateException e) {
                // 같은 세션의 다른 요청(가입을 두 번 누름 등)이 먼저 끝냈다
            }
        }
    }
}
