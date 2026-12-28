package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.board.global.config.ApiErrors;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.SocialProvider;
import org.board.member.dto.SocialAccountResponse;
import org.board.member.dto.SocialLinkRequest;
import org.board.member.dto.SocialLinkResponse;
import org.board.member.service.SocialAccountService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.security.Principal;
import java.util.List;

/** 내 소셜 계정의 연결·해제(docs/56). */
@Tag(name = "회원")
@RestController
@RequestMapping("/api/members/me/social-accounts")
public class SocialAccountController {

    /** 연결 주소를 요청한 브라우저를 확인하는 쿠키. 소셜 로그인 시작 경로에만 실린다. */
    public static final String LINK_COOKIE = "social_link";
    private static final String LINK_COOKIE_PATH = "/api/auth/oauth2";

    private final SocialAccountService socialAccountService;
    private final ClientRegistrationRepository clientRegistrationRepository;
    private final boolean secureCookie;

    public SocialAccountController(SocialAccountService socialAccountService,
                                   ClientRegistrationRepository clientRegistrationRepository,
                                   @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookie) {
        this.socialAccountService = socialAccountService;
        this.clientRegistrationRepository = clientRegistrationRepository;
        this.secureCookie = secureCookie;
    }

    @Operation(summary = "연결된 소셜 계정 목록")
    @GetMapping
    public List<SocialAccountResponse> findAll(Principal principal) {
        return socialAccountService.findAll(principal.getName());
    }

    @Operation(summary = "소셜 계정 연결 시작 (본문에 비밀번호)",
            description = "돌려받은 url로 5분 안에 페이지를 이동합니다. 한 번만 쓸 수 있고 이 응답의 쿠키가 있는 브라우저에서만 열리므로, "
                    + "다른 출처의 프론트엔드는 `credentials: 'include'`로 부릅니다.")
    @ApiErrors({ErrorCode.WRONG_PASSWORD, ErrorCode.SOCIAL_PROVIDER_NOT_FOUND,
            ErrorCode.SOCIAL_ACCOUNT_ALREADY_LINKED, ErrorCode.PASSWORD_ATTEMPTS_EXCEEDED})
    @PostMapping("/{provider}")
    public SocialLinkResponse startLink(Principal principal, @PathVariable String provider,
                                        @Valid @RequestBody SocialLinkRequest request, HttpServletResponse response) {
        SocialProvider socialProvider = find(provider);
        if (clientRegistrationRepository.findByRegistrationId(provider) == null) {
            throw new BusinessException(ErrorCode.SOCIAL_PROVIDER_NOT_FOUND);
        }
        SocialAccountService.LinkTicket ticket =
                socialAccountService.requestLink(principal.getName(), socialProvider, request.password());
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(LINK_COOKIE, ticket.browserSecret())
                .httpOnly(true)
                .secure(secureCookie)
                .sameSite("Strict")
                .path(LINK_COOKIE_PATH)
                .maxAge(ticket.ttl())
                .build().toString());
        return new SocialLinkResponse(ServletUriComponentsBuilder.fromCurrentContextPath()
                .path(LINK_COOKIE_PATH + "/" + provider).queryParam("link", ticket.token()).toUriString());
    }

    /** 제공자 설정을 끈 뒤에도 남은 연결은 해제할 수 있다. */
    @Operation(summary = "소셜 계정 연결 해제")
    @ApiErrors({ErrorCode.SOCIAL_PROVIDER_NOT_FOUND, ErrorCode.SOCIAL_ACCOUNT_NOT_LINKED, ErrorCode.PASSWORD_NOT_SET})
    @DeleteMapping("/{provider}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unlink(Principal principal, @PathVariable String provider) {
        socialAccountService.unlink(principal.getName(), find(provider));
    }

    private static SocialProvider find(String provider) {
        return SocialProvider.find(provider)
                .orElseThrow(() -> new BusinessException(ErrorCode.SOCIAL_PROVIDER_NOT_FOUND));
    }
}
