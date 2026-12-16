package org.board.post.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.board.global.config.ApiErrors;
import org.board.global.exception.ErrorCode;
import org.board.post.service.BookmarkService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 스크랩·취소(docs/18). 내 스크랩 목록은 MyActivityController에 있다. */
@Tag(name = "스크랩")
@RestController
public class BookmarkController {

    private final BookmarkService bookmarkService;

    public BookmarkController(BookmarkService bookmarkService) {
        this.bookmarkService = bookmarkService;
    }

    @Operation(summary = "스크랩")
    @ApiErrors({ErrorCode.POST_NOT_FOUND})
    @PostMapping("/api/posts/{id}/bookmarks")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void bookmark(Principal principal, @PathVariable Long id) {
        bookmarkService.bookmark(principal.getName(), id);
    }

    @Operation(summary = "스크랩 취소")
    @ApiErrors({ErrorCode.POST_NOT_FOUND})
    @DeleteMapping("/api/posts/{id}/bookmarks")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unbookmark(Principal principal, @PathVariable Long id) {
        bookmarkService.unbookmark(principal.getName(), id);
    }
}
