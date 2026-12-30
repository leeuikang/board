package org.board.member.controller;

import org.board.attachment.dto.UnattachedFileResponse;
import org.board.attachment.service.AttachmentService;
import org.board.board.dto.BoardResponse;
import org.board.comment.dto.MyCommentResponse;
import org.board.comment.service.CommentService;
import org.board.global.config.SecurityConfig;
import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.dto.PageResponse;
import org.board.post.dto.PostSummaryResponse;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MyActivityController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class MyActivityControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    PostService postService;

    @MockitoBean
    CommentService commentService;

    @MockitoBean
    BookmarkService bookmarkService;

    @MockitoBean
    AttachmentService attachmentService;

    @Test
    void 내_글_목록은_200과_페이지를_반환한다() throws Exception {
        PostSummaryResponse post = new PostSummaryResponse(1L, new BoardResponse("FREE", "자유", false), "제목", "작성자", 7L, null, 0, 0, 0, LocalDateTime.now(), LocalDateTime.now(), null, false, false, false, List.of());
        given(postService.findMine("user@test.com", 0, 10)).willReturn(new PageResponse<>(List.of(post), 0, 10, 1, 1));

        mockMvc.perform(get("/api/members/me/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void 내_글_목록은_page와_size를_전달한다() throws Exception {
        given(postService.findMine("user@test.com", 2, 5)).willReturn(new PageResponse<>(List.of(), 2, 5, 11, 3));

        mockMvc.perform(get("/api/members/me/posts").param("page", "2").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(5));
    }

    @Test
    void 팔로우한_회원의_글은_200과_페이지를_반환하고_범위를_벗어나면_400이다() throws Exception {
        given(postService.findByFollower("user@test.com", 0, 10)).willReturn(new PageResponse<>(List.of(), 0, 10, 0, 0));

        mockMvc.perform(get("/api/members/me/following/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/members/me/following/posts").param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me/following/posts").param("size", "101")).andExpect(status().isBadRequest());
    }

    @Test
    @WithAnonymousUser
    void 팔로우한_회원의_글은_로그인_없이_요청하면_401을_반환한다() throws Exception {
        mockMvc.perform(get("/api/members/me/following/posts")).andExpect(status().isUnauthorized());
    }

    @Test
    void 내_댓글_목록은_200과_게시글_제목을_포함한_페이지를_반환한다() throws Exception {
        MyCommentResponse comment = new MyCommentResponse(
                7L, 3L, null, "글 제목", "댓글", false, 0, LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.of(2026, 1, 2, 3, 4, 5));
        given(commentService.findMine("user@test.com", 0, 10))
                .willReturn(new PageResponse<>(List.of(comment), 0, 10, 1, 1));

        mockMvc.perform(get("/api/members/me/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(7))
                .andExpect(jsonPath("$.content[0].postId").value(3))
                .andExpect(jsonPath("$.content[0].postTitle").value("글 제목"))
                .andExpect(jsonPath("$.content[0].editedAt").value("2026-01-02T03:04:05"))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void 잘못된_page_size는_400을_반환한다() throws Exception {
        mockMvc.perform(get("/api/members/me/posts").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        mockMvc.perform(get("/api/members/me/posts").param("size", "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me/comments").param("size", "101"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me/comments").param("page", "-1"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me/posts").param("page", "10000001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("page: 10000000 이하여야 합니다."));
        mockMvc.perform(get("/api/members/me/comments").param("page", "10000001"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_요청하면_401을_반환한다() throws Exception {
        mockMvc.perform(get("/api/members/me/posts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/members/me/comments"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void 붙지_않은_내_파일_목록은_200과_올린_시각을_포함한_페이지를_반환한다() throws Exception {
        UnattachedFileResponse file = new UnattachedFileResponse(5L, "cat.png", "image/png", 3, "/api/attachments/5",
                LocalDateTime.of(2026, 1, 2, 3, 4, 5));
        given(attachmentService.findMyUnattached("user@test.com", 0, 10))
                .willReturn(new PageResponse<>(List.of(file), 0, 10, 1, 1));

        mockMvc.perform(get("/api/members/me/attachments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.content[0].originalName").value("cat.png"))
                .andExpect(jsonPath("$.content[0].contentType").value("image/png"))
                .andExpect(jsonPath("$.content[0].size").value(3))
                .andExpect(jsonPath("$.content[0].url").value("/api/attachments/5"))
                .andExpect(jsonPath("$.content[0].createdAt").value("2026-01-02T03:04:05"))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void 붙지_않은_내_파일_목록의_page_size가_범위를_벗어나면_400을_반환한다() throws Exception {
        mockMvc.perform(get("/api/members/me/attachments").param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me/attachments").param("size", "101")).andExpect(status().isBadRequest());
    }

    @Test
    @WithAnonymousUser
    void 붙지_않은_내_파일_목록은_로그인_없이_요청하면_401을_반환한다() throws Exception {
        mockMvc.perform(get("/api/members/me/attachments")).andExpect(status().isUnauthorized());
    }
}
