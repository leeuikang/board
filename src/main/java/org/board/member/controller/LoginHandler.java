package org.board.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.board.member.dto.MemberResponse;
import org.springframework.security.core.Authentication;

/**
 * 인증에 성공한 뒤 로그인 상태를 만드는 방법. 세션 저장 또는 JWT 발급.
 * 반환값이 로그인 응답 본문이 된다.
 */
public interface LoginHandler {

    Object login(Authentication authentication, MemberResponse member,
                 HttpServletRequest request, HttpServletResponse response);
}
