package org.board.member.controller;

import jakarta.validation.Valid;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.MemberSignUpRequest;
import org.board.member.service.MemberService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@RestController
@RequestMapping("/api/members")
public class MemberController {

    private final MemberService memberService;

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
}
