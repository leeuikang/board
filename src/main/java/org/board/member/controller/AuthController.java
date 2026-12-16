package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.board.global.config.ApiErrors;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.EmailChangeConfirmRequest;
import org.board.member.dto.EmailVerificationConfirmRequest;
import org.board.member.dto.LoginRequest;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.PasswordResetConfirmRequest;
import org.board.member.dto.PasswordResetRequest;
import org.board.member.service.AuthService;
import org.board.member.service.EmailChangeService;
import org.board.member.service.EmailVerificationService;
import org.board.member.service.MemberService;
import org.board.member.service.PasswordResetService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "인증")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final MemberService memberService;
    private final LoginHandler loginHandler;
    private final PasswordResetService passwordResetService;
    private final EmailVerificationService emailVerificationService;
    private final EmailChangeService emailChangeService;

    public AuthController(AuthService authService, MemberService memberService, LoginHandler loginHandler,
                          PasswordResetService passwordResetService,
                          EmailVerificationService emailVerificationService,
                          EmailChangeService emailChangeService) {
        this.authService = authService;
        this.memberService = memberService;
        this.loginHandler = loginHandler;
        this.passwordResetService = passwordResetService;
        this.emailVerificationService = emailVerificationService;
        this.emailChangeService = emailChangeService;
    }

    /** 세션 모드는 회원 정보, JWT 모드는 토큰 + 회원 정보를 돌려준다. */
    @Operation(summary = "로그인")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.LOGIN_FAILED, ErrorCode.PASSWORD_ATTEMPTS_EXCEEDED})
    @PostMapping("/login")
    public Object login(@Valid @RequestBody LoginRequest request,
                        HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        Authentication authentication = authService.authenticate(request);
        MemberResponse member = memberService.findByEmail(authentication.getName());
        return loginHandler.login(authentication, member, httpRequest, httpResponse);
    }

    /** 가입 여부를 드러내지 않도록 없는 이메일·탈퇴한 회원도 204다. 메일은 가입된 회원에게만 간다(docs/28). */
    @Operation(summary = "비밀번호 재설정 메일 요청")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.PASSWORD_RESET_RATE_LIMITED})
    @PostMapping("/password-reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void requestPasswordReset(@Valid @RequestBody PasswordResetRequest request) {
        passwordResetService.requestReset(request.email());
    }

    /** 바꾼 뒤 이전 로그인 상태는 모두 끊긴다. 새 비밀번호로 다시 로그인한다(docs/28). */
    @Operation(summary = "비밀번호 재설정 (메일의 토큰)")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.INVALID_PASSWORD_RESET_TOKEN, ErrorCode.NEW_PASSWORD_TOO_LONG})
    @PostMapping("/password-reset/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmPasswordReset(@Valid @RequestBody PasswordResetConfirmRequest request) {
        passwordResetService.confirm(request);
    }

    /** 메일 링크를 다른 기기에서 열 수 있으므로 로그인 없이 부른다. 인증하면 다시 로그인하지 않아도 바로 쓸 수 있다(docs/29). */
    @Operation(summary = "이메일 인증 (메일의 토큰)")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.INVALID_EMAIL_VERIFICATION_TOKEN})
    @PostMapping("/email-verification/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmEmailVerification(@Valid @RequestBody EmailVerificationConfirmRequest request) {
        emailVerificationService.confirm(request.token());
    }

    /**
     * 메일 링크를 다른 기기에서 열 수 있으므로 로그인 없이 부른다. 바뀌면 이전 로그인은 모두 끊기고, 새 이메일로 다시 로그인한다(docs/32).
     */
    @Operation(summary = "이메일 변경 확인 (메일의 토큰)")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.INVALID_EMAIL_CHANGE_TOKEN, ErrorCode.MEMBER_SUSPENDED, ErrorCode.EMAIL_CHANGE_SUSPENDED,
            ErrorCode.DUPLICATE_EMAIL})
    @PostMapping("/email-change/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmEmailChange(@Valid @RequestBody EmailChangeConfirmRequest request) {
        emailChangeService.confirm(request.token());
    }
}
