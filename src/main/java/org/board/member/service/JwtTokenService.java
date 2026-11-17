package org.board.member.service;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

import java.time.Duration;
import java.time.Instant;

/** JWT 모드에서만 등록된다({@code JwtAuthConfig}). */
public class JwtTokenService {

    private final JwtEncoder jwtEncoder;
    private final Duration expiration;

    public JwtTokenService(JwtEncoder jwtEncoder, Duration expiration) {
        this.jwtEncoder = jwtEncoder;
        this.expiration = expiration;
    }

    public String issue(String email) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(email) // Principal.getName()이 세션 모드와 같이 이메일이 되도록
                .issuedAt(now)
                .expiresAt(now.plus(expiration))
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
