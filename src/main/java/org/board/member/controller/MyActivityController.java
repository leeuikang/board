package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.attachment.dto.UnattachedFileResponse;
import org.board.attachment.service.AttachmentService;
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

@Tag(name = "내 활동")
@RestController
@RequestMapping("/api/members/me")
public class MyActivityController {

    private final PostService postService;
    private final CommentService commentService;
    private final BookmarkService bookmarkService;
    private final AttachmentService attachmentService;

    public MyActivityController(PostService postService, CommentService commentService,
                                BookmarkService bookmarkService, AttachmentService attachmentService) {
        this.postService = postService;
        this.commentService = commentService;
        this.bookmarkService = bookmarkService;
        this.attachmentService = attachmentService;
    }

    @Operation(summary = "내 글 목록")
    @GetMapping("/posts")
    public PageResponse<PostSummaryResponse> myPosts(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return postService.findMine(principal.getName(), page, size);
    }

    @Operation(summary = "팔로우한 회원의 글 (최신순, 공지 포함)")
    @GetMapping("/following/posts")
    public PageResponse<PostSummaryResponse> followingPosts(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return postService.findByFollower(principal.getName(), page, size);
    }

    @Operation(summary = "내 댓글 목록")
    @GetMapping("/comments")
    public PageResponse<MyCommentResponse> myComments(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return commentService.findMine(principal.getName(), page, size);
    }

    @Operation(summary = "내 스크랩 목록")
    @GetMapping("/bookmarks")
    public PageResponse<BookmarkedPostResponse> myBookmarks(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return bookmarkService.findMine(principal.getName(), page, size);
    }

    @Operation(summary = "붙지 않은 내 파일 목록 (글에서 떼어진 파일 포함, 최신순)")
    @GetMapping("/attachments")
    public PageResponse<UnattachedFileResponse> myUnattachedFiles(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return attachmentService.findMyUnattached(principal.getName(), page, size);
    }
}
