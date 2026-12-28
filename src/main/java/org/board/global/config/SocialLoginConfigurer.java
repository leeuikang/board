package org.board.global.config;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;

/** 소셜 로그인의 Security 설정(docs/56). {@link SocialLoginConfig}가 등록하고 {@link SecurityConfig}가 적용한다. */
@FunctionalInterface
public interface SocialLoginConfigurer {

    void configure(HttpSecurity http);
}
