package org.board.comment.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.dto.CommentThreadResponse;
import org.board.comment.dto.CommentUpdateRequest;
import org.board.comment.service.CommentService;
import org.board.global.dto.PageResponse;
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

@RestController
public class CommentController {

    private final CommentService commentService;

    public CommentController(CommentService commentService) {
        this.commentService = commentService;
    }

    @PostMapping("/api/posts/{postId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentResponse create(Principal principal, @PathVariable Long postId,
                                  @Valid @RequestBody CommentCreateRequest request) {
        return commentService.create(principal.getName(), postId, request);
    }

    @GetMapping("/api/posts/{postId}/comments")
    public PageResponse<CommentThreadResponse> findAllByPost(
            @PathVariable Long postId,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return commentService.findAllByPost(postId, page, size);
    }

    @GetMapping("/api/comments/{id}/replies")
    public PageResponse<CommentResponse> findReplies(
            @PathVariable Long id,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return commentService.findReplies(id, page, size);
    }

    @PutMapping("/api/comments/{id}")
    public CommentResponse update(Principal principal, @PathVariable Long id,
                                  @Valid @RequestBody CommentUpdateRequest request) {
        return commentService.update(principal.getName(), id, request);
    }

    @DeleteMapping("/api/comments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal principal, @PathVariable Long id) {
        commentService.delete(principal.getName(), id);
    }
}
