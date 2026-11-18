package org.board.global.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;

/** 인증된 요청의 로그인 상태(세션·토큰)가 아직 유효한지 판단한다. {@link CredentialsCheckFilter}가 쓴다. */
@FunctionalInterface
public interface LoginStateChecker {

    boolean isValid(Authentication authentication, HttpServletRequest request);
}
