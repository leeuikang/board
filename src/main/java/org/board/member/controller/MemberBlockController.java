package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.global.config.ApiErrors;
import org.board.global.dto.PageResponse;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.BlockedMemberResponse;
import org.board.member.service.MemberBlockService;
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

/** 회원 차단(docs/30). */
@Tag(name = "회원")
@RestController
@RequestMapping("/api/members")
public class MemberBlockController {

    private final MemberBlockService memberBlockService;

    public MemberBlockController(MemberBlockService memberBlockService) {
        this.memberBlockService = memberBlockService;
    }

    @Operation(summary = "회원 차단 (이미 차단했어도 204)",
            description = "id는 글·댓글 응답의 authorId. 로그인한 내 목록에서 그 회원의 글이 빠지고 댓글은 가려지며, "
                    + "그 회원의 댓글·답글로 알림이 생기지 않는다. 상대에게 알리지 않는다. 최대 1,000명.")
    @ApiErrors({ErrorCode.CANNOT_BLOCK_SELF, ErrorCode.MEMBER_NOT_FOUND, ErrorCode.MEMBER_WITHDRAWN,
            ErrorCode.BLOCK_LIMIT_EXCEEDED})
    @PostMapping("/{id}/block")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void block(Principal principal, @PathVariable Long id) {
        memberBlockService.block(principal.getName(), id);
    }

    @Operation(summary = "차단 해제 (차단하지 않았어도 204)")
    @ApiErrors({ErrorCode.MEMBER_NOT_FOUND, ErrorCode.MEMBER_WITHDRAWN})
    @DeleteMapping("/{id}/block")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unblock(Principal principal, @PathVariable Long id) {
        memberBlockService.unblock(principal.getName(), id);
    }

    @Operation(summary = "내 차단 목록 (최근 차단 순)")
    @GetMapping("/me/blocks")
    public PageResponse<BlockedMemberResponse> myBlocks(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return memberBlockService.findMine(principal.getName(), page, size);
    }
}
