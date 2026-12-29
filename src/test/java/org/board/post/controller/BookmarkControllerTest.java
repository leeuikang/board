package org.board.post.controller;

import org.board.attachment.service.AttachmentService;
import org.board.board.dto.BoardResponse;
import org.board.comment.service.CommentService;
import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.controller.MyActivityController;
import org.board.post.dto.BookmarkedPostResponse;
import org.board.post.service.BookmarkService;
import org.board.post.service.PostService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 스크랩(docs/18)의 상태 코드. */
@WebMvcTest({BookmarkController.class, MyActivityController.class})
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class BookmarkControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    BookmarkService bookmarkService;

    @MockitoBean
    AttachmentService attachmentService; // MyActivityController가 쓴다(docs/52)

    @MockitoBean
    PostService postService;

    @MockitoBean
    CommentService commentService;

    @Test
    void 스크랩과_취소는_204다() throws Exception {
        mockMvc.perform(post("/api/posts/1/bookmarks")).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/posts/1/bookmarks")).andExpect(status().isNoContent());

        verify(bookmarkService).bookmark("user@test.com", 1L);
        verify(bookmarkService).unbookmark("user@test.com", 1L);
    }

    @Test
    void 없는_글이면_404다() throws Exception {
        willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND)).given(bookmarkService).bookmark("user@test.com", 999L);
        willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND)).given(bookmarkService).unbookmark("user@test.com", 999L);

        mockMvc.perform(post("/api/posts/999/bookmarks")).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/posts/999/bookmarks")).andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_스크랩_취소_목록_모두_401이다() throws Exception {
        mockMvc.perform(post("/api/posts/1/bookmarks")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/posts/1/bookmarks")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/bookmarks")).andExpect(status().isUnauthorized());

        verifyNoInteractions(bookmarkService);
    }

    @Test
    void 내_스크랩_목록은_200과_스크랩한_시각을_담은_페이지다() throws Exception {
        LocalDateTime at = LocalDateTime.of(2026, 11, 26, 10, 0);
        BookmarkedPostResponse row = new BookmarkedPostResponse(
                1L, new BoardResponse("FREE", "자유", false), "제목", "작성자", 7L, null, 3, 2, 7, at, at, null, at.plusHours(1), true, List.of("spring"));
        given(bookmarkService.findMine("user@test.com", 1, 5)).willReturn(new PageResponse<>(List.of(row), 1, 5, 6, 2));

        mockMvc.perform(get("/api/members/me/bookmarks").param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.content[0].title").value("제목"))
                .andExpect(jsonPath("$.content[0].authorId").value(7))
                .andExpect(jsonPath("$.content[0].commentCount").value(2))
                .andExpect(jsonPath("$.content[0].bookmarkedAt").value("2026-11-26T11:00:00"))
                .andExpect(jsonPath("$.content[0].liked").value(true))
                .andExpect(jsonPath("$.content[0].bookmarked").doesNotExist()) // 늘 true라 넣지 않는다(docs/50)
                .andExpect(jsonPath("$.totalElements").value(6));
    }

    @Test
    void 내_스크랩_목록은_기본_page_0_size_10이고_범위를_벗어나면_400이다() throws Exception {
        given(bookmarkService.findMine("user@test.com", 0, 10)).willReturn(new PageResponse<>(List.of(), 0, 10, 0, 0));
        mockMvc.perform(get("/api/members/me/bookmarks")).andExpect(status().isOk());
        verify(bookmarkService).findMine("user@test.com", 0, 10);

        mockMvc.perform(get("/api/members/me/bookmarks").param("size", "101")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me/bookmarks").param("page", "-1")).andExpect(status().isBadRequest());
    }
}
