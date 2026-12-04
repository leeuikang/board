package org.board.global.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.Cookie;
import org.board.member.controller.JwtLoginHandler;
import org.board.member.controller.LoginHandler;
import org.board.member.controller.RefreshTokenCookies;
import org.board.member.repository.MemberRepository;
import org.board.member.repository.RefreshTokenRepository;
import org.board.member.service.JwtTokenService;
import org.board.member.service.RefreshTokenService;
import org.board.member.service.SecurityEventLogger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.web.util.WebUtils;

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
    AuthModeConfigurer jwtAuthMode(NimbusJwtDecoder jwtDecoder, RefreshTokenService refreshTokenService,
                                   RefreshTokenCookies refreshTokenCookies) {
        // 서명·만료는 디코더가, 회원 존재와 비밀번호 변경·재가입 이후 발급 여부는 CredentialsCheckFilter가 본다.
        DefaultBearerTokenResolver defaultResolver = new DefaultBearerTokenResolver();
        // 만료된 토큰을 계속 보내는 클라이언트도 다시 로그인하고 글을 볼 수 있도록 공개 요청에서는 잘못된 토큰을 무시한다.
        // 공개 조회(GET)에 붙은 올바른 토큰은 써서, 로그인한 회원의 목록에서 차단한 회원을 뺀다(docs/30).
        // 그래서 공개 조회는 토큰을 두 번 검증한다. 가입·로그인 같은 공개 POST는 지금처럼 토큰을 보지 않는다.
        BearerTokenResolver resolver = request -> {
            if (!SecurityConfig.PUBLIC_ENDPOINTS.matches(request)) {
                return defaultResolver.resolve(request);
            }
            if (!HttpMethod.GET.matches(request.getMethod())) {
                return null;
            }
            try {
                String token = defaultResolver.resolve(request);
                if (token != null) {
                    jwtDecoder.decode(token);
                }
                return token;
            } catch (OAuth2AuthenticationException | JwtException e) {
                return null;
            }
        };
        return (http, entryPoint) -> http
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // 액세스 토큰 없이도 쿠키의 리프레시 토큰을 폐기하고 쿠키를 지운다(docs/12)
                .logout(logout -> logout.addLogoutHandler((request, response, authentication) -> {
                    Cookie cookie = WebUtils.getCookie(request, RefreshTokenCookies.NAME);
                    if (cookie != null && !cookie.getValue().isEmpty()) {
                        refreshTokenService.revoke(cookie.getValue());
                    }
                    response.addHeader(HttpHeaders.SET_COOKIE, refreshTokenCookies.clear());
                }))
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
    RefreshTokenService refreshTokenService(RefreshTokenRepository refreshTokenRepository,
                                            MemberRepository memberRepository, SecurityEventLogger securityEventLogger,
                                            @Value("${board.jwt.refresh-expiration}") Duration expiration,
                                            @Value("${board.jwt.refresh-reuse-grace}") Duration reuseGrace) {
        return new RefreshTokenService(refreshTokenRepository, memberRepository, securityEventLogger, expiration,
                reuseGrace);
    }

    /** Secure는 세션 쿠키와 같은 설정을 따른다(prod만 켜짐). */
    @Bean
    RefreshTokenCookies refreshTokenCookies(RefreshTokenService refreshTokenService,
                                            @Value("${server.servlet.session.cookie.secure:false}") boolean secure) {
        return new RefreshTokenCookies(refreshTokenService.getExpiration(), secure);
    }

    @Bean
    LoginHandler jwtLoginHandler(JwtTokenService jwtTokenService, RefreshTokenService refreshTokenService,
                                 RefreshTokenCookies refreshTokenCookies) {
        return new JwtLoginHandler(jwtTokenService, refreshTokenService, refreshTokenCookies);
    }
}
