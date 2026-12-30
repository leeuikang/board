package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.global.config.ApiErrors;
import org.board.global.dto.PageResponse;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.FollowedMemberResponse;
import org.board.member.service.MemberFollowService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 회원 팔로우(docs/60). 팔로우한 회원의 글(/api/members/me/following/posts)은 MyActivityController다. */
@Tag(name = "회원")
@RestController
@RequestMapping("/api/members")
public class MemberFollowController {

    private final MemberFollowService memberFollowService;

    public MemberFollowController(MemberFollowService memberFollowService) {
        this.memberFollowService = memberFollowService;
    }

    @Operation(summary = "회원 팔로우 (이미 팔로우했어도 204)",
            description = "id는 글·댓글 응답의 authorId. 상대에게 알리지 않는다. 내가 차단한 회원은 409. 최대 1,000명.")
    @ApiErrors({ErrorCode.CANNOT_FOLLOW_SELF, ErrorCode.MEMBER_NOT_FOUND, ErrorCode.MEMBER_WITHDRAWN,
            ErrorCode.CANNOT_FOLLOW_BLOCKED, ErrorCode.FOLLOW_LIMIT_EXCEEDED})
    @PostMapping("/{id}/follow")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void follow(Principal principal, @PathVariable Long id) {
        memberFollowService.follow(principal.getName(), id);
    }

    @Operation(summary = "팔로우 취소 (팔로우하지 않았어도 204)")
    @ApiErrors({ErrorCode.MEMBER_NOT_FOUND, ErrorCode.MEMBER_WITHDRAWN})
    @DeleteMapping("/{id}/follow")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unfollow(Principal principal, @PathVariable Long id) {
        memberFollowService.unfollow(principal.getName(), id);
    }

    @Operation(summary = "내 팔로우 목록 (최근 팔로우 순)")
    @GetMapping("/me/following")
    public PageResponse<FollowedMemberResponse> myFollowing(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return memberFollowService.findMine(principal.getName(), page, size);
    }
}
