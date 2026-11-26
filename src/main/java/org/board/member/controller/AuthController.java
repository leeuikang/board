package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.board.member.dto.LoginRequest;
import org.board.member.dto.MemberResponse;
import org.board.member.service.AuthService;
import org.board.member.service.MemberService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "인증")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final MemberService memberService;
    private final LoginHandler loginHandler;

    public AuthController(AuthService authService, MemberService memberService, LoginHandler loginHandler) {
        this.authService = authService;
        this.memberService = memberService;
        this.loginHandler = loginHandler;
    }

    /** 세션 모드는 회원 정보, JWT 모드는 토큰 + 회원 정보를 돌려준다. */
    @Operation(summary = "로그인")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @PostMapping("/login")
    public Object login(@Valid @RequestBody LoginRequest request,
                        HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        Authentication authentication = authService.authenticate(request);
        MemberResponse member = memberService.findByEmail(authentication.getName());
        return loginHandler.login(authentication, member, httpRequest, httpResponse);
    }
}
