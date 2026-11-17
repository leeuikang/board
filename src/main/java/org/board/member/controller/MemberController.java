package org.board.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.MemberSignUpRequest;
import org.board.member.dto.MemberUpdateRequest;
import org.board.member.dto.MemberWithdrawRequest;
import org.board.member.dto.PasswordChangeRequest;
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

@RestController
@RequestMapping("/api/members")
public class MemberController {

    private final MemberService memberService;
    private final SecurityContextLogoutHandler logoutHandler = new SecurityContextLogoutHandler();

    public MemberController(MemberService memberService) {
        this.memberService = memberService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MemberResponse signUp(@Valid @RequestBody MemberSignUpRequest request) {
        return memberService.signUp(request);
    }

    @GetMapping("/me")
    public MemberResponse me(Principal principal) {
        return memberService.findByEmail(principal.getName());
    }

    @PatchMapping("/me")
    public MemberResponse updateMe(Principal principal, @Valid @RequestBody MemberUpdateRequest request) {
        return memberService.updateNickname(principal.getName(), request);
    }

    /** 바꾼 뒤에는 로그인 상태를 끊는다(세션 모드는 세션 무효화, JWT 모드는 서버에 지울 상태가 없다). */
    @PutMapping("/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(Authentication authentication, @Valid @RequestBody PasswordChangeRequest request,
                               HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        memberService.changePassword(authentication.getName(), request);
        logoutHandler.logout(httpRequest, httpResponse, authentication);
    }

    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(Authentication authentication, @Valid @RequestBody MemberWithdrawRequest request,
                         HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        memberService.withdraw(authentication.getName(), request);
        logoutHandler.logout(httpRequest, httpResponse, authentication);
    }
}
