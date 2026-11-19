package org.board.member.service;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.dto.LoginRequest;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final LoginAttemptService loginAttemptService;

    public AuthService(AuthenticationManager authenticationManager, LoginAttemptService loginAttemptService) {
        this.authenticationManager = authenticationManager;
        this.loginAttemptService = loginAttemptService;
    }

    /**
     * 가입된 이메일인지와 상관없이 같은 이메일로 연속 실패하면 막는다(막힌 동안에는 올바른 비밀번호도 429).
     * 비교 전에 시도를 실패로 미리 세어, 동시에 보낸 요청으로 기준 횟수를 넘겨 대입하지 못하게 한다.
     */
    public Authentication authenticate(LoginRequest request) {
        String email = Member.normalizeEmail(request.email());
        if (!loginAttemptService.tryAcquire(email)) {
            throw new BusinessException(ErrorCode.PASSWORD_ATTEMPTS_EXCEEDED);
        }
        try {
            Authentication authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(email, request.password()));
            loginAttemptService.reset(email);
            return authentication;
        } catch (AuthenticationException e) {
            throw new BusinessException(ErrorCode.LOGIN_FAILED);
        }
    }
}
