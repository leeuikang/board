package org.board.global.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.board.member.controller.JwtLoginHandler;
import org.board.member.controller.LoginHandler;
import org.board.member.domain.Member;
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
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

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
        // 서명·만료 검사(기본 검증)에 더해, 토큰의 회원이 지금 있는 회원이고 그 회원이 가입한 뒤에 발급된 토큰인지 본다.
        // 탈퇴한 회원의 토큰, 탈퇴 전에 발급되어 같은 이메일로 다시 가입한 계정을 가리키게 된 토큰을 만료 전이어도 401로 거부한다.
        OAuth2TokenValidator<Jwt> memberExists = jwt -> memberRepository.findByEmail(jwt.getSubject())
                .filter(member -> isIssuedAfterSignUp(jwt, member))
                .map(member -> OAuth2TokenValidatorResult.success())
                .orElseGet(() -> OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "유효하지 않은 회원의 토큰입니다.", null)));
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

    /**
     * iat는 초 단위로 잘려 담기므로, 가입한 그 초에 발급된 토큰도 통과하도록 가입 시각도 초 단위로 자른다.
     * 서버 한 대(같은 시계)와 초 미만까지 저장하는 가입 시각 컬럼을 전제로 한다(docs/08 참고).
     */
    private static boolean isIssuedAfterSignUp(Jwt jwt, Member member) {
        Instant signedUpAt = member.getCreatedAt().truncatedTo(ChronoUnit.SECONDS)
                .atZone(ZoneId.systemDefault()).toInstant();
        return jwt.getIssuedAt() != null && !jwt.getIssuedAt().isBefore(signedUpAt);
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
