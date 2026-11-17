package org.board.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.TokenLoginResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

import java.time.Duration;
import java.time.Instant;

public class JwtLoginHandler implements LoginHandler {

    private final JwtEncoder jwtEncoder;
    private final Duration expiration;

    public JwtLoginHandler(JwtEncoder jwtEncoder, Duration expiration) {
        this.jwtEncoder = jwtEncoder;
        this.expiration = expiration;
    }

    @Override
    public TokenLoginResponse login(Authentication authentication, MemberResponse member,
                                    HttpServletRequest request, HttpServletResponse response) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(authentication.getName()) // Principal.getName()이 세션 모드와 같이 이메일이 되도록
                .issuedAt(now)
                .expiresAt(now.plus(expiration))
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new TokenLoginResponse(token, "Bearer", member);
    }
}
