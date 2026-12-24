package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.board.global.config.ApiErrors;
import org.board.global.dto.PageResponse;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.MemberSuspendRequest;
import org.board.member.dto.RoleChangeRequest;
import org.board.member.dto.SuspendedMemberResponse;
import org.board.member.service.MemberProfileService;
import org.board.member.service.MemberService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
    private final MemberProfileService memberProfileService;

    public AdminMemberController(MemberService memberService, MemberProfileService memberProfileService) {
        this.memberService = memberService;
        this.memberProfileService = memberProfileService;
    }

    @Operation(summary = "회원 역할 변경 (관리자)")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.CANNOT_DEMOTE_ADMIN, ErrorCode.CANNOT_PROMOTE_SUSPENDED,
            ErrorCode.MEMBER_NOT_FOUND})
    @PutMapping("/role")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeRole(Principal principal, @Valid @RequestBody RoleChangeRequest request) {
        memberService.changeRole(principal.getName(), request);
    }

    @Operation(summary = "회원 정지 (관리자)", description = "days를 빼면 영구 정지. 정지된 회원은 글·댓글 작성·수정, 신고, 프로필(닉네임·자기소개·이미지) 수정을 할 수 없다.")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.CANNOT_SUSPEND_ADMIN, ErrorCode.MEMBER_NOT_FOUND})
    @PutMapping("/suspension")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void suspend(Principal principal, @Valid @RequestBody MemberSuspendRequest request) {
        memberService.suspend(principal.getName(), request);
    }

    @Operation(summary = "정지 회원 목록 (관리자)",
            description = "지금 정지 중인 회원. 끝 시각이 빠른 순, 영구 정지(suspendedUntil null)는 맨 뒤. q로 이메일·닉네임 부분 일치 검색.")
    @ApiErrors({ErrorCode.FORBIDDEN})
    @GetMapping("/suspended")
    public PageResponse<SuspendedMemberResponse> findSuspended(
            Principal principal,
            @RequestParam(required = false) @Size(max = 100, message = "100자 이하여야 합니다.") String q,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return memberService.findSuspended(principal.getName(), q, page, size);
    }

    @Operation(summary = "정지 해제 (관리자)")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.MEMBER_NOT_FOUND})
    @DeleteMapping("/suspension")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsuspend(Principal principal,
                          @RequestParam @NotBlank(message = "이메일은 필수입니다.")
                          @Email(message = "이메일 형식이 올바르지 않습니다.")
                          @Size(max = 255, message = "이메일은 255자 이하여야 합니다.") String email) {
        memberService.unsuspend(principal.getName(), email);
    }

    @Operation(summary = "프로필 초기화 (관리자)", description = "자기소개와 프로필 이미지를 지운다. 닉네임은 그대로다. 지울 것이 없어도 204.")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.MEMBER_NOT_FOUND, ErrorCode.MEMBER_WITHDRAWN})
    @DeleteMapping("/{id}/profile")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetProfile(Principal principal, @PathVariable Long id) {
        memberProfileService.reset(principal.getName(), id);
    }
}
