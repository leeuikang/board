package org.board.global.config;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.board.global.exception.ErrorCode;
import org.board.global.exception.ErrorResponse;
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
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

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
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/posts"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/posts/**"));

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper objectMapper,
                                            AuthModeConfigurer authMode, LoginStateChecker loginStateChecker) {
        AuthenticationEntryPoint entryPoint =
                (req, res, ex) -> writeError(objectMapper, res, ErrorCode.UNAUTHORIZED);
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
        return http.build();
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
