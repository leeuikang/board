package org.board.post.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.board.global.config.ApiErrors;
import org.board.global.exception.ErrorCode;
import org.board.post.service.PostService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 고정 공지 지정·해제(docs/24). 관리자인지는 서비스에서 DB의 현재 역할로 확인한다(docs/13). */
@Tag(name = "관리자")
@RestController
@RequestMapping("/api/admin/posts")
public class AdminPostController {

    private final PostService postService;

    public AdminPostController(PostService postService) {
        this.postService = postService;
    }

    @Operation(summary = "글 고정 (관리자, 이미 고정됐어도 204)")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.POST_NOT_FOUND})
    @PutMapping("/{id}/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void pin(Principal principal, @PathVariable Long id) {
        postService.pin(principal.getName(), id);
    }

    @Operation(summary = "글 고정 해제 (관리자, 고정되지 않았어도 204)")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.POST_NOT_FOUND})
    @DeleteMapping("/{id}/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unpin(Principal principal, @PathVariable Long id) {
        postService.unpin(principal.getName(), id);
    }
}
