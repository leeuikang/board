package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.board.member.dto.MemberSuspendRequest;
import org.board.member.dto.RoleChangeRequest;
import org.board.member.service.MemberService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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

    @Operation(summary = "회원 정지 (관리자)", description = "days를 빼면 영구 정지. 정지된 회원은 글·댓글 작성·수정, 신고, 닉네임 수정을 할 수 없다.")
    @PutMapping("/suspension")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void suspend(Principal principal, @Valid @RequestBody MemberSuspendRequest request) {
        memberService.suspend(principal.getName(), request);
    }

    @Operation(summary = "정지 해제 (관리자)")
    @DeleteMapping("/suspension")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsuspend(Principal principal,
                          @RequestParam @NotBlank(message = "이메일은 필수입니다.")
                          @Email(message = "이메일 형식이 올바르지 않습니다.")
                          @Size(max = 255, message = "이메일은 255자 이하여야 합니다.") String email) {
        memberService.unsuspend(principal.getName(), email);
    }
}
