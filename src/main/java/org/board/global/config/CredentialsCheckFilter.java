package org.board.global.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 인증된 요청마다 로그인 상태가 아직 유효한지 본다(세션·JWT 공통, docs/10).
 * 유효하지 않으면 인증을 지우고 세션은 무효화한다. 그러면 보호된 경로는 401, 공개 경로는 비로그인 요청으로 처리된다.
 * 빈으로 등록하지 않는다. Filter 빈은 서블릿 필터로도 자동 등록되어 Security 체인 밖에서 먼저 실행되기 때문이다.
 */
public class CredentialsCheckFilter extends OncePerRequestFilter {

    private final LoginStateChecker loginStateChecker;

    public CredentialsCheckFilter(LoginStateChecker loginStateChecker) {
        this.loginStateChecker = loginStateChecker;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)
                && !loginStateChecker.isValid(authentication, request)) {
            SecurityContextHolder.clearContext();
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
        }
        chain.doFilter(request, response);
    }
}
