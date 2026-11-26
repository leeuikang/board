package org.board.post.controller;

import org.board.post.service.BookmarkService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 스크랩·취소(docs/18). 내 스크랩 목록은 MyActivityController에 있다. */
@RestController
public class BookmarkController {

    private final BookmarkService bookmarkService;

    public BookmarkController(BookmarkService bookmarkService) {
        this.bookmarkService = bookmarkService;
    }

    @PostMapping("/api/posts/{id}/bookmarks")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void bookmark(Principal principal, @PathVariable Long id) {
        bookmarkService.bookmark(principal.getName(), id);
    }

    @DeleteMapping("/api/posts/{id}/bookmarks")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unbookmark(Principal principal, @PathVariable Long id) {
        bookmarkService.unbookmark(principal.getName(), id);
    }
}
