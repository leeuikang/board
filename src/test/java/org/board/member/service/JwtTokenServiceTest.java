package org.board.member.service;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class JwtTokenServiceTest {

    private final SecretKey key = new SecretKeySpec(
            "test-only-jwt-secret-0123456789abcdefghij".getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    private final NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();

    @Test
    void 발급한_토큰의_subject는_이메일이고_만료는_발급시각_더하기_설정값이다() {
        JwtTokenService service = new JwtTokenService(new NimbusJwtEncoder(new ImmutableSecret<>(key)), Duration.ofMinutes(30));
        Instant before = Instant.now();

        Jwt jwt = decoder.decode(service.issue("a@test.com"));

        assertThat(jwt.getSubject()).isEqualTo("a@test.com");
        assertThat(jwt.getIssuedAt()).isCloseTo(before, within(Duration.ofSeconds(5)));
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(30));
        assertThat(jwt.getHeaders()).containsEntry("alg", "HS256");
    }
}
