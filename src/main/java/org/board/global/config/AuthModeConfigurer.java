package org.board.global.config;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.AuthenticationEntryPoint;

/**
 * 로그인 방식(세션/JWT)마다 다른 Security 설정. {@code board.auth.mode}에 따라 하나만 등록된다.
 */
@FunctionalInterface
public interface AuthModeConfigurer {

    void configure(HttpSecurity http, AuthenticationEntryPoint entryPoint);
}
