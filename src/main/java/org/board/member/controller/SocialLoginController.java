package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.board.global.config.ApiErrors;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.SocialSignUpRequest;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.SocialLoginError;
import org.board.member.service.SocialLoginService;
import org.board.member.service.SocialProfile;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/** 소셜 로그인(docs/56). 제공자로 보내는 것과 콜백은 Spring Security 필터가 처리한다({@code SocialLoginConfig}). */
@Tag(name = "인증")
@RestController
@RequestMapping("/api/auth/oauth2")
public class SocialLoginController {

    private final ClientRegistrationRepository clientRegistrationRepository;
    private final SocialLoginService socialLoginService;
    private final SocialSignUpSession signUpSession;
    private final LoginHandler loginHandler;
    private final SocialLoginRedirects redirects;
    private final SecurityEventLogger securityEventLogger;

    public SocialLoginController(ClientRegistrationRepository clientRegistrationRepository,
                                 SocialLoginService socialLoginService, SocialSignUpSession signUpSession,
                                 LoginHandler loginHandler, SocialLoginRedirects redirects,
                                 SecurityEventLogger securityEventLogger) {
        this.clientRegistrationRepository = clientRegistrationRepository;
        this.socialLoginService = socialLoginService;
        this.signUpSession = signUpSession;
        this.loginHandler = loginHandler;
        this.redirects = redirects;
        this.securityEventLogger = securityEventLogger;
    }

    /**
     * 시작할 수 있는 요청은 필터가 제공자로 보내므로 여기까지 오지 않는다. 오는 것은 둘뿐이다:
     * 모르거나 설정하지 않은 제공자(404), 쓸 수 없는 연결 주소(프론트엔드로 돌려보냄).
     */
    @Operation(summary = "소셜 로그인 시작 (브라우저로 이동)",
            description = "fetch가 아니라 페이지 이동으로 엽니다. provider는 google·kakao이고, 끝나면 프론트엔드의 /social-login으로 "
                    + "`result`(login·sign_up·linked) 또는 `error`를 붙여 돌아갑니다.",
            responses = @ApiResponse(responseCode = "302", description = "제공자의 로그인 화면"))
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.SOCIAL_PROVIDER_NOT_FOUND})
    @GetMapping("/{provider}")
    public void start(@PathVariable String provider, @RequestParam(required = false) String link,
                      HttpServletResponse response) throws IOException {
        if (link == null || clientRegistrationRepository.findByRegistrationId(provider) == null) {
            throw new BusinessException(ErrorCode.SOCIAL_PROVIDER_NOT_FOUND);
        }
        securityEventLogger.socialLoginFailed(SocialLoginError.LINK_EXPIRED, "-");
        response.sendRedirect(redirects.error(SocialLoginError.LINK_EXPIRED));
    }

    /** 콜백이 {@code result=sign_up}으로 끝났을 때 닉네임을 받아 가입하고 로그인한다. 응답은 로그인과 같다. */
    @Operation(summary = "소셜 가입 마치기 (닉네임)",
            description = "소셜 로그인이 `result=sign_up`으로 끝난 브라우저에서 10분 안에 부릅니다. 응답은 로그인과 같습니다.")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.INVALID_SOCIAL_SIGN_UP, ErrorCode.SIGN_UP_SUSPENDED, ErrorCode.DUPLICATE_EMAIL})
    @PostMapping("/sign-up")
    @ResponseStatus(HttpStatus.CREATED)
    public Object signUp(@Valid @RequestBody SocialSignUpRequest request,
                         HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        SocialProfile profile = signUpSession.find(httpRequest)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_SOCIAL_SIGN_UP));
        MemberResponse member = socialLoginService.signUp(profile, request.nickname());
        signUpSession.clear(httpRequest);
        Object body = loginHandler.login(SocialLoginResultHandler.authentication(member), member,
                httpRequest, httpResponse);
        loginHandler.endTemporarySession(httpRequest);
        return body;
    }
}
