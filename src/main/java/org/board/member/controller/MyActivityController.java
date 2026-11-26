package org.board.member.controller;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.comment.dto.MyCommentResponse;
import org.board.comment.service.CommentService;
import org.board.global.dto.PageResponse;
import org.board.post.dto.BookmarkedPostResponse;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.service.BookmarkService;
import org.board.post.service.PostService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@RestController
@RequestMapping("/api/members/me")
public class MyActivityController {

    private final PostService postService;
    private final CommentService commentService;
    private final BookmarkService bookmarkService;

    public MyActivityController(PostService postService, CommentService commentService,
                                BookmarkService bookmarkService) {
        this.postService = postService;
        this.commentService = commentService;
        this.bookmarkService = bookmarkService;
    }

    @GetMapping("/posts")
    public PageResponse<PostSummaryResponse> myPosts(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return postService.findMine(principal.getName(), page, size);
    }

    @GetMapping("/comments")
    public PageResponse<MyCommentResponse> myComments(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return commentService.findMine(principal.getName(), page, size);
    }

    @GetMapping("/bookmarks")
    public PageResponse<BookmarkedPostResponse> myBookmarks(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return bookmarkService.findMine(principal.getName(), page, size);
    }
}
