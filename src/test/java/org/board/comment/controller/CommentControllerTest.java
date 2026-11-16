package org.board.comment.controller;

import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.dto.CommentUpdateRequest;
import org.board.comment.service.CommentService;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CommentController.class)
class CommentControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    CommentService commentService;

    private final CommentResponse response = new CommentResponse(
            1L, 10L, "댓글", "작성자", LocalDateTime.now(), LocalDateTime.now());

    @Test
    void 작성하면_201과_댓글을_반환한다() throws Exception {
        given(commentService.create(eq(10L), any(CommentCreateRequest.class))).willReturn(response);

        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글", "author": "작성자"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.postId").value(10));
    }

    @Test
    void 목록은_200과_댓글_배열을_반환한다() throws Exception {
        given(commentService.findAllByPost(10L)).willReturn(List.of(response));

        mockMvc.perform(get("/api/posts/10/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].content").value("댓글"));
    }

    @Test
    void 수정하면_200과_수정된_댓글을_반환한다() throws Exception {
        given(commentService.update(eq(1L), any(CommentUpdateRequest.class))).willReturn(response);

        mockMvc.perform(put("/api/comments/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
    }

    @Test
    void 삭제하면_204를_반환한다() throws Exception {
        mockMvc.perform(delete("/api/comments/1"))
                .andExpect(status().isNoContent());

        verify(commentService).delete(1L);
    }

    @Test
    void 없는_게시글에_작성하면_404를_반환한다() throws Exception {
        given(commentService.create(eq(99L), any(CommentCreateRequest.class)))
                .willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND));

        mockMvc.perform(post("/api/posts/99/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글", "author": "작성자"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("게시글을 찾을 수 없습니다."));
    }

    @Test
    void 없는_게시글의_목록은_404를_반환한다() throws Exception {
        given(commentService.findAllByPost(99L)).willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND));

        mockMvc.perform(get("/api/posts/99/comments"))
                .andExpect(status().isNotFound());
    }

    @Test
    void 없는_댓글을_수정하면_404를_반환한다() throws Exception {
        given(commentService.update(eq(99L), any(CommentUpdateRequest.class)))
                .willThrow(new BusinessException(ErrorCode.COMMENT_NOT_FOUND));

        mockMvc.perform(put("/api/comments/99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("댓글을 찾을 수 없습니다."));
    }

    @Test
    void 없는_댓글을_삭제하면_404를_반환한다() throws Exception {
        willThrow(new BusinessException(ErrorCode.COMMENT_NOT_FOUND)).given(commentService).delete(99L);

        mockMvc.perform(delete("/api/comments/99"))
                .andExpect(status().isNotFound());
    }

    @Test
    void 본문이_비어있으면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": " ", "author": "작성자"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("content: 본문은 필수입니다."));
    }

    @Test
    void 본문이_500자를_넘으면_400을_반환한다() throws Exception {
        mockMvc.perform(put("/api/comments/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "%s"}
                                """.formatted("가".repeat(501))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("content: 본문은 500자 이하여야 합니다."));
    }

    @Test
    void 수정_본문이_비어있으면_400을_반환한다() throws Exception {
        mockMvc.perform(put("/api/comments/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": ""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("content: 본문은 필수입니다."));
    }

    @Test
    void 작성자가_20자를_넘으면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글", "author": "%s"}
                                """.formatted("가".repeat(21))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("author: 작성자는 20자 이하여야 합니다."));
    }

    @Test
    void 수정_요청의_author는_오류_없이_무시된다() throws Exception {
        given(commentService.update(eq(1L), any(CommentUpdateRequest.class))).willReturn(response);

        mockMvc.perform(put("/api/comments/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "새 댓글", "author": "다른사람"}
                                """))
                .andExpect(status().isOk());

        verify(commentService).update(1L, new CommentUpdateRequest("새 댓글"));
    }

    @Test
    void 작성자가_없으면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("author: 작성자는 필수입니다."));
    }
}
