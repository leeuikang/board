package org.board.global.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.board.member.controller.JwtLoginHandler;
import org.board.member.controller.LoginHandler;
import org.board.member.repository.MemberRepository;
import org.board.member.service.JwtTokenService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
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

    public JwtAuthConfig(@Value("${board.jwt.secret:}") String secret) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) { // 기본 키 없이, 키가 없거나 짧으면 시작 시점에 실패
            throw new IllegalStateException("JWT 모드에서는 board.jwt.secret(환경변수 BOARD_JWT_SECRET)을 "
                    + MIN_SECRET_BYTES + "바이트 이상으로 설정해야 합니다.");
        }
        this.key = new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder() {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    NimbusJwtDecoder jwtDecoder() {
        return NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    AuthModeConfigurer jwtAuthMode(NimbusJwtDecoder jwtDecoder, MemberRepository memberRepository) {
        // 서명·만료 검사(기본 검증)에 더해, 탈퇴해서 없어진 회원의 토큰은 만료 전이어도 401로 거부한다
        OAuth2TokenValidator<Jwt> memberExists = jwt -> memberRepository.existsByEmail(jwt.getSubject())
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "존재하지 않는 회원입니다.", null));
        jwtDecoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(), memberExists));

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
    JwtTokenService jwtTokenService(JwtEncoder jwtEncoder, @Value("${board.jwt.expiration}") Duration expiration) {
        return new JwtTokenService(jwtEncoder, expiration);
    }

    @Bean
    LoginHandler jwtLoginHandler(JwtTokenService jwtTokenService) {
        return new JwtLoginHandler(jwtTokenService);
    }
}
