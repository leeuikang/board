package org.board.comment.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.comment.domain.CommentSort;
import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.dto.CommentThreadResponse;
import org.board.comment.dto.CommentUpdateRequest;
import org.board.comment.service.CommentService;
import org.board.global.config.ApiErrors;
import org.board.global.dto.PageResponse;
import org.board.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "댓글")
@RestController
public class CommentController {

    private final CommentService commentService;

    public CommentController(CommentService commentService) {
        this.commentService = commentService;
    }

    @Operation(summary = "댓글·답글 작성 (parentId가 있으면 답글)")
    @ApiErrors({ErrorCode.MEMBER_SUSPENDED, ErrorCode.EMAIL_NOT_VERIFIED, ErrorCode.POST_NOT_FOUND,
            ErrorCode.INVALID_PARENT_COMMENT, ErrorCode.COMMENT_RATE_LIMITED})
    @PostMapping("/api/posts/{postId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentResponse create(Principal principal, @PathVariable Long postId,
                                  @Valid @RequestBody CommentCreateRequest request) {
        return commentService.create(principal.getName(), postId, request);
    }

    @Operation(summary = "댓글 목록 (최상위 댓글 + 답글 수·처음 3개, sort: oldest, likes)")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.INVALID_COMMENT_SORT, ErrorCode.POST_NOT_FOUND})
    @GetMapping("/api/posts/{postId}/comments")
    public PageResponse<CommentThreadResponse> findAllByPost(
            Principal principal, // 공개 요청이라 로그인하지 않았으면 null. 로그인했으면 차단한 회원의 댓글을 가린다(docs/30)
            @PathVariable Long postId,
            @RequestParam(defaultValue = "oldest") String sort,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return commentService.findAllByPost(principal == null ? null : principal.getName(), postId,
                CommentSort.from(sort), page, size);
    }

    @Operation(summary = "답글 목록")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.COMMENT_NOT_FOUND})
    @GetMapping("/api/comments/{id}/replies")
    public PageResponse<CommentResponse> findReplies(
            Principal principal, // 공개 요청이라 로그인하지 않았으면 null(docs/30)
            @PathVariable Long id,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return commentService.findReplies(principal == null ? null : principal.getName(), id, page, size);
    }

    @Operation(summary = "댓글 수정 (본인만)")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.MEMBER_SUSPENDED, ErrorCode.COMMENT_NOT_FOUND,
            ErrorCode.REPORTED_COMMENT_LOCKED})
    @PutMapping("/api/comments/{id}")
    public CommentResponse update(Principal principal, @PathVariable Long id,
                                  @Valid @RequestBody CommentUpdateRequest request) {
        return commentService.update(principal.getName(), id, request);
    }

    @Operation(summary = "댓글 좋아요 (이미 눌렀어도 204)")
    @ApiErrors({ErrorCode.COMMENT_NOT_FOUND})
    @PostMapping("/api/comments/{id}/likes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void like(Principal principal, @PathVariable Long id) {
        commentService.like(principal.getName(), id);
    }

    @Operation(summary = "댓글 좋아요 취소 (누르지 않았어도 204)")
    @ApiErrors({ErrorCode.COMMENT_NOT_FOUND})
    @DeleteMapping("/api/comments/{id}/likes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unlike(Principal principal, @PathVariable Long id) {
        commentService.unlike(principal.getName(), id);
    }

    @Operation(summary = "댓글 삭제 (본인·관리자, 답글이 있으면 삭제 표시)")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.COMMENT_NOT_FOUND, ErrorCode.REPORTED_COMMENT_LOCKED})
    @DeleteMapping("/api/comments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal principal, @PathVariable Long id) {
        commentService.delete(principal.getName(), id);
    }
}
