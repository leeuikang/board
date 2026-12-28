package org.board.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.board.member.domain.Member;
import org.board.member.domain.SocialProvider;
import org.board.member.dto.MemberResponse;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.SocialAccountService;
import org.board.member.service.SocialLinkStart;
import org.board.member.service.SocialLoginError;
import org.board.member.service.SocialLoginException;
import org.board.member.service.SocialLoginService;
import org.board.member.service.SocialProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Optional;

/**
 * 제공자에서 돌아온 요청의 마무리(docs/56). ID 토큰 검증까지 Spring Security가 끝낸 뒤 불린다.
 * 로그인 상태는 이메일·비밀번호 로그인과 같은 {@link LoginHandler}로 만들어, 이후의 확인(10·21)이 똑같이 적용된다.
 * 화면 이동이라 JSON 대신 프론트엔드로 돌려보낸다.
 */
@Component
public class SocialLoginResultHandler implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

    /** 연결 주소에서 시작했으면 {@link SocialLinkStart}가 담긴다(인가 요청의 속성이자 콜백 요청의 속성 이름). */
    public static final String LINK_START = "SOCIAL_LINK_START";

    private static final Logger log = LoggerFactory.getLogger(SocialLoginResultHandler.class);
    private static final int EMAIL_MAX_LENGTH = 255; // DB 컬럼 길이

    private final SocialLoginService socialLoginService;
    private final SocialAccountService socialAccountService;
    private final SocialSignUpSession signUpSession;
    private final LoginHandler loginHandler;
    private final SocialLoginRedirects redirects;
    private final SecurityEventLogger securityEventLogger;

    public SocialLoginResultHandler(SocialLoginService socialLoginService, SocialAccountService socialAccountService,
                                    SocialSignUpSession signUpSession, LoginHandler loginHandler,
                                    SocialLoginRedirects redirects, SecurityEventLogger securityEventLogger) {
        this.socialLoginService = socialLoginService;
        this.socialAccountService = socialAccountService;
        this.signUpSession = signUpSession;
        this.loginHandler = loginHandler;
        this.redirects = redirects;
        this.securityEventLogger = securityEventLogger;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        String target;
        try {
            target = complete(request, response, profile((OAuth2AuthenticationToken) authentication));
        } catch (SocialLoginException e) {
            fail(request, response, e.getError(), "-");
            return;
        } catch (RuntimeException e) { // 화면 이동 중이라 500 JSON을 보여 주지 않는다
            log.error("소셜 로그인 처리 실패", e);
            fail(request, response, SocialLoginError.FAILED, "server_error");
            return;
        }
        response.sendRedirect(target);
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        String code = exception instanceof OAuth2AuthenticationException e ? e.getError().getErrorCode() : "-";
        fail(request, response, "access_denied".equals(code) ? SocialLoginError.CANCELLED : SocialLoginError.FAILED,
                code);
    }

    private String complete(HttpServletRequest request, HttpServletResponse response, SocialProfile profile) {
        if (request.getAttribute(LINK_START) instanceof SocialLinkStart start) {
            socialAccountService.link(start, profile);
            loginHandler.endTemporarySession(request);
            return redirects.linked();
        }
        Optional<MemberResponse> member = socialLoginService.login(profile);
        if (member.isEmpty()) {
            signUpSession.save(request, profile);
            return redirects.signUp();
        }
        // JWT 모드의 액세스 토큰(반환값)은 URL에 실을 수 없어 버린다. 화면은 리프레시 토큰 쿠키로 재발급받는다
        loginHandler.login(authentication(member.get()), member.get(), request, response);
        signUpSession.clear(request);
        loginHandler.endTemporarySession(request);
        return redirects.loggedIn();
    }

    private void fail(HttpServletRequest request, HttpServletResponse response, SocialLoginError error, String detail)
            throws IOException {
        securityEventLogger.socialLoginFailed(error, detail);
        loginHandler.endTemporarySession(request);
        response.sendRedirect(redirects.error(error));
    }

    /** 이메일·비밀번호 로그인처럼 인증 이름이 회원의 이메일이다. */
    static Authentication authentication(MemberResponse member) {
        return UsernamePasswordAuthenticationToken.authenticated(member.email(), null,
                AuthorityUtils.createAuthorityList("ROLE_USER"));
    }

    private static SocialProfile profile(OAuth2AuthenticationToken token) {
        SocialProvider provider = SocialProvider.find(token.getAuthorizedClientRegistrationId()).orElseThrow();
        OidcUser user = (OidcUser) token.getPrincipal();
        String email = user.getEmail();
        if (email == null || email.isBlank() || email.length() > EMAIL_MAX_LENGTH) {
            return new SocialProfile(provider, user.getSubject(), null, false);
        }
        // 카카오의 ID 토큰에는 이메일 인증 여부가 없다. 우리 메일로 확인한다
        boolean verified = provider == SocialProvider.GOOGLE && Boolean.TRUE.equals(user.getEmailVerified());
        return new SocialProfile(provider, user.getSubject(), Member.normalizeEmail(email), verified);
    }
}
