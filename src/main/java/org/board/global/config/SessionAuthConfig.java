package org.board.global.config;

import org.board.member.controller.LoginHandler;
import org.board.member.controller.SessionLoginHandler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "board.auth.mode", havingValue = "session", matchIfMissing = true)
public class SessionAuthConfig {

    @Bean
    AuthModeConfigurer sessionAuthMode() {
        return (http, entryPoint) -> {
            // 세션은 Spring Security 기본 동작(HttpSession에 SecurityContext 저장)을 그대로 쓴다.
        };
    }

    @Bean
    LoginHandler sessionLoginHandler() {
        return new SessionLoginHandler();
    }
}
