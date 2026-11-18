package org.board.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.board.member.dto.MemberResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

import java.time.Instant;

public class SessionLoginHandler implements LoginHandler {

    /** 로그인한 시각(Instant). 이보다 뒤에 비밀번호를 바꿨거나 다시 가입한 회원이면 이 세션은 무효다. */
    public static final String LOGIN_AT = "LOGIN_AT";

    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();

    @Override
    public MemberResponse login(Authentication authentication, MemberResponse member,
                                HttpServletRequest request, HttpServletResponse response) {
        if (request.getSession(false) != null) {
            request.changeSessionId(); // 세션 고정 공격 방지
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        securityContextRepository.saveContext(context, request, response);
        request.getSession().setAttribute(LOGIN_AT, Instant.now());
        return member;
    }
}
