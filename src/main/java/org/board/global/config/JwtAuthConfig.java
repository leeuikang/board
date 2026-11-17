package org.board.global.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.board.member.controller.JwtLoginHandler;
import org.board.member.controller.LoginHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

@Configuration
@ConditionalOnProperty(name = "board.auth.mode", havingValue = "jwt")
public class JwtAuthConfig {

    private final SecretKey key;

    private static final int MIN_SECRET_BYTES = 32; // HS256은 256비트 이상 키가 필요

    public JwtAuthConfig(@Value("${board.jwt.secret}") String secret) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) { // 로그인 시 500이 아니라 시작 시점에 실패하도록
            throw new IllegalStateException("board.jwt.secret은 " + MIN_SECRET_BYTES + "바이트 이상이어야 합니다.");
        }
        this.key = new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder() {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder jwtDecoder() {
        return NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    AuthModeConfigurer jwtAuthMode(JwtDecoder jwtDecoder) {
        DefaultBearerTokenResolver defaultResolver = new DefaultBearerTokenResolver();
        // 만료된 토큰을 계속 보내는 클라이언트도 다시 로그인하고 글을 볼 수 있도록 공개 요청에서는 토큰을 무시
        BearerTokenResolver resolver = request ->
                SecurityConfig.PUBLIC_ENDPOINTS.matches(request) ? null : defaultResolver.resolve(request);
        return (http, entryPoint) -> http
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .oauth2ResourceServer(o -> o
                        .bearerTokenResolver(resolver)
                        .authenticationEntryPoint(entryPoint) // 잘못된·만료된 토큰도 같은 401 JSON으로
                        .jwt(jwt -> jwt.decoder(jwtDecoder)));
    }

    @Bean
    LoginHandler jwtLoginHandler(JwtEncoder jwtEncoder, @Value("${board.jwt.expiration}") Duration expiration) {
        return new JwtLoginHandler(jwtEncoder, expiration);
    }
}
