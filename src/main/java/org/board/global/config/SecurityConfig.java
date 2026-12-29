package org.board.global.config;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.board.global.exception.ErrorCode;
import org.board.global.exception.ErrorResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;

/**
 * 세션·JWT 공통 설정. 방식별 설정은 {@code board.auth.mode}에 따라
 * {@link SessionAuthConfig} 또는 {@link JwtAuthConfig} 중 하나가 적용된다.
 */
@Configuration
@Import({SessionAuthConfig.class, JwtAuthConfig.class})
public class SecurityConfig {

    /** 로그인 없이 접근 가능한 요청. JWT 모드는 여기에 실린 토큰을 검사하지 않는다. */
    static final RequestMatcher PUBLIC_ENDPOINTS = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/members"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/login"),
            // 액세스 토큰이 만료된 뒤에 부르므로 공개. 리프레시 토큰 쿠키로 확인한다(JWT 모드에만 있음, docs/12)
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/refresh"),
            // 소셜 로그인의 시작·콜백·가입 마치기(docs/56). 콜백은 제공자에서 돌아오는 화면 이동이다
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/auth/oauth2/*"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/auth/oauth2/*/callback"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/oauth2/sign-up"),
            // 비밀번호를 잊은 사용자가 부른다(docs/28)
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/password-reset"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/password-reset/confirm"),
            // 메일 링크를 다른 기기에서 열 수 있다(docs/29·32)
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/email-verification/confirm"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/email-change/confirm"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/posts"),
            // 글 수정 이력(docs/36)은 작성자·관리자만 보므로 로그인이 필요하다
            new AndRequestMatcher(PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/posts/**"),
                    new NegatedRequestMatcher(
                            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/posts/*/revisions"))),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/comments/*/replies"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/boards"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/tags"),
            // 파일 받기(docs/42). 볼 수 있는지는 서비스가 글·올린 회원으로 가린다
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/attachments/*"),
            // 회원 글 목록(docs/27). 숫자 id만: /api/members/me/posts(내 글)는 로그인이 필요하다
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/members/{id:\\d+}/posts"),
            // 회원 프로필과 이미지(docs/53). 숫자 id만: /api/members/me(내 정보)는 로그인이 필요하다
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/members/{id:\\d+}"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/members/{id:\\d+}/profile-image"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/actuator/health"),
            // API 문서(docs/19). prod 프로필에서는 꺼져 있어 404다
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/v3/api-docs/**"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/swagger-ui.html"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/swagger-ui/**"));

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper objectMapper,
                                            AuthModeConfigurer authMode, LoginStateChecker loginStateChecker,
                                            ObjectProvider<SocialLoginConfigurer> socialLogin,
                                            @Value("${board.cors.allowed-origins:}") List<String> allowedOrigins) {
        AuthenticationEntryPoint entryPoint =
                (req, res, ex) -> writeError(objectMapper, res, ErrorCode.UNAUTHORIZED);
        List<String> origins = allowedOrigins.stream().map(String::trim).filter(o -> !o.isEmpty()).toList();
        if (!origins.isEmpty()) { // 비어 있으면 CORS를 켜지 않는다(같은 출처만)
            http.cors(cors -> cors.configurationSource(corsConfigurationSource(origins)));
        }
        http
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        // 오류 응답(/error 포워드)은 누구나 받아야 한다. 막으면 비로그인 사용자에게 모든 오류가 401로 보인다.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(PUBLIC_ENDPOINTS).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler((req, res, ex) -> writeError(objectMapper, res, ErrorCode.FORBIDDEN)))
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .logoutSuccessHandler((req, res, auth) -> res.setStatus(HttpStatus.NO_CONTENT.value())))
                // 인증(세션 복원·토큰 검증) 뒤, 권한 검사 전에 로그인 상태가 아직 유효한지 본다
                .addFilterBefore(new CredentialsCheckFilter(loginStateChecker), AuthorizationFilter.class);
        authMode.configure(http, entryPoint);
        socialLogin.ifAvailable(configurer -> configurer.configure(http));
        return http.build();
    }

    /**
     * 허용한 출처만 연다(docs/12). 세션 쿠키·리프레시 토큰 쿠키를 실어야 하므로 allowCredentials이고,
     * 그래서 허용한 출처는 로그인한 사용자 이름으로 요청할 수 있다. 실수로 모두 열지 않도록 {@code *}는 시작 시점에 거부한다.
     */
    static CorsConfigurationSource corsConfigurationSource(List<String> allowedOrigins) {
        if (allowedOrigins.contains("*")) {
            throw new IllegalStateException("board.cors.allowed-origins에 *는 쓸 수 없습니다. 허용할 출처를 직접 적어 주세요.");
        }
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        config.setAllowedHeaders(List.of("Content-Type", "Authorization"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) {
        return configuration.getAuthenticationManager();
    }

    private void writeError(ObjectMapper objectMapper, HttpServletResponse res, ErrorCode code) throws IOException {
        res.setStatus(code.getStatus().value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write(objectMapper.writeValueAsString(
                new ErrorResponse(code.getStatus().value(), code.getMessage())));
    }
}
