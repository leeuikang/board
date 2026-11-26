package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.board.member.dto.RoleChangeRequest;
import org.board.member.service.MemberService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 관리자 전용. 관리자인지는 서비스에서 DB의 현재 역할로 확인한다(docs/13). */
@Tag(name = "관리자")
@RestController
@RequestMapping("/api/admin/members")
public class AdminMemberController {

    private final MemberService memberService;

    public AdminMemberController(MemberService memberService) {
        this.memberService = memberService;
    }

    @Operation(summary = "회원 역할 변경 (관리자)")
    @PutMapping("/role")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeRole(Principal principal, @Valid @RequestBody RoleChangeRequest request) {
        memberService.changeRole(principal.getName(), request);
    }
}
