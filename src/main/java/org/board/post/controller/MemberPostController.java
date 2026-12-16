package org.board.post.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.global.config.ApiErrors;
import org.board.global.exception.ErrorCode;
import org.board.post.dto.MemberPostsResponse;
import org.board.post.service.PostService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 회원 글 목록(docs/27). 내 글 목록(/api/members/me/posts)은 MyActivityController다. */
@Tag(name = "게시글")
@RestController
@RequestMapping("/api/members")
public class MemberPostController {

    private final PostService postService;

    public MemberPostController(PostService postService) {
        this.postService = postService;
    }

    @Operation(summary = "회원 글 목록 (최신순, 공지 포함)",
            description = "id는 글·댓글 응답의 authorId. 없는 회원·탈퇴한 회원은 404.")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.MEMBER_NOT_FOUND, ErrorCode.MEMBER_WITHDRAWN})
    @GetMapping("/{id}/posts")
    public MemberPostsResponse findByMember(
            Principal principal, // 공개 요청이라 로그인하지 않았으면 null(docs/30)
            @PathVariable Long id,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return postService.findByMember(principal == null ? null : principal.getName(), id, page, size);
    }
}
