package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.board.global.config.ApiErrors;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.EmailChangeRequest;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.MemberSignUpRequest;
import org.board.member.dto.MemberUpdateRequest;
import org.board.member.dto.MemberWithdrawRequest;
import org.board.member.dto.PasswordChangeRequest;
import org.board.member.service.EmailVerificationService;
import org.board.member.service.MemberService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "회원")
@RestController
@RequestMapping("/api/members")
public class MemberController {

    private final MemberService memberService;
    private final EmailVerificationService emailVerificationService;
    private final SecurityContextLogoutHandler logoutHandler = new SecurityContextLogoutHandler();

    public MemberController(MemberService memberService, EmailVerificationService emailVerificationService) {
        this.memberService = memberService;
        this.emailVerificationService = emailVerificationService;
    }

    @Operation(summary = "회원 가입")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.PASSWORD_TOO_LONG, ErrorCode.SIGN_UP_SUSPENDED, ErrorCode.DUPLICATE_EMAIL})
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MemberResponse signUp(@Valid @RequestBody MemberSignUpRequest request) {
        return memberService.signUp(request);
    }

    @Operation(summary = "내 정보")
    @GetMapping("/me")
    public MemberResponse me(Principal principal) {
        return memberService.findByEmail(principal.getName());
    }

    @Operation(summary = "닉네임·자기소개 수정 (보낸 필드만 바꿈)")
    @ApiErrors({ErrorCode.EMPTY_MEMBER_UPDATE, ErrorCode.MEMBER_SUSPENDED})
    @PatchMapping("/me")
    public MemberResponse updateMe(Principal principal, @Valid @RequestBody MemberUpdateRequest request) {
        return memberService.updateMe(principal.getName(), request);
    }

    /** 이미 인증했으면 메일 없이 204다(docs/29). */
    @Operation(summary = "인증 메일 다시 받기")
    @ApiErrors({ErrorCode.EMAIL_VERIFICATION_RATE_LIMITED})
    @PostMapping("/me/email-verification")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resendEmailVerification(Principal principal) {
        emailVerificationService.resend(principal.getName());
    }

    /** 새 이메일로 확인 링크를 보낸다. 이메일은 링크로 확인할 때 바뀐다(docs/32). */
    @Operation(summary = "이메일 변경 요청 (본문에 새 이메일과 비밀번호)")
    @ApiErrors({ErrorCode.SAME_EMAIL, ErrorCode.WRONG_PASSWORD, ErrorCode.MEMBER_SUSPENDED,
            ErrorCode.EMAIL_CHANGE_SUSPENDED, ErrorCode.DUPLICATE_EMAIL, ErrorCode.PASSWORD_ATTEMPTS_EXCEEDED,
            ErrorCode.EMAIL_CHANGE_RATE_LIMITED})
    @PostMapping("/me/email-change")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void requestEmailChange(Principal principal, @Valid @RequestBody EmailChangeRequest request) {
        memberService.requestEmailChange(principal.getName(), request);
    }

    /** 바꾼 뒤에는 로그인 상태를 끊는다(세션 모드는 세션 무효화, JWT 모드는 서버에 지울 상태가 없다). */
    @Operation(summary = "비밀번호 변경")
    @ApiErrors({ErrorCode.NEW_PASSWORD_TOO_LONG, ErrorCode.WRONG_PASSWORD, ErrorCode.PASSWORD_ATTEMPTS_EXCEEDED})
    @PutMapping("/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(Authentication authentication, @Valid @RequestBody PasswordChangeRequest request,
                               HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        memberService.changePassword(authentication.getName(), request);
        logoutHandler.logout(httpRequest, httpResponse, authentication);
    }

    @Operation(summary = "탈퇴 (본문에 비밀번호)")
    @ApiErrors({ErrorCode.WRONG_PASSWORD, ErrorCode.ADMIN_CANNOT_WITHDRAW, ErrorCode.PASSWORD_ATTEMPTS_EXCEEDED})
    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(Authentication authentication, @Valid @RequestBody MemberWithdrawRequest request,
                         HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        memberService.withdraw(authentication.getName(), request);
        logoutHandler.logout(httpRequest, httpResponse, authentication);
    }
}
