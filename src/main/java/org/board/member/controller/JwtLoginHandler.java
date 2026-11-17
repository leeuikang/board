package org.board.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.TokenLoginResponse;
import org.board.member.service.JwtTokenService;
import org.springframework.security.core.Authentication;

public class JwtLoginHandler implements LoginHandler {

    private final JwtTokenService jwtTokenService;

    public JwtLoginHandler(JwtTokenService jwtTokenService) {
        this.jwtTokenService = jwtTokenService;
    }

    @Override
    public TokenLoginResponse login(Authentication authentication, MemberResponse member,
                                    HttpServletRequest request, HttpServletResponse response) {
        return new TokenLoginResponse(jwtTokenService.issue(authentication.getName()), "Bearer", member);
    }
}
