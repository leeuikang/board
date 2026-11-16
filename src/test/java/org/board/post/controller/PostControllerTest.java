package org.board.post.controller;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostPageResponse;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.service.PostService;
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

@WebMvcTest(PostController.class)
class PostControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    PostService postService;

    private final PostResponse response = new PostResponse(
            1L, "제목", "본문", "작성자", LocalDateTime.now(), LocalDateTime.now());

    @Test
    void 작성하면_201과_생성된_글을_반환한다() throws Exception {
        given(postService.create(any(PostCreateRequest.class))).willReturn(response);

        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "제목", "content": "본문", "author": "작성자"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.title").value("제목"));
    }

    @Test
    void 목록은_200과_페이지를_반환한다() throws Exception {
        given(postService.findAll(0, 10)).willReturn(new PostPageResponse(List.of(response), 0, 10, 1, 1));

        mockMvc.perform(get("/api/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void 상세는_200과_글을_반환한다() throws Exception {
        given(postService.findById(1L)).willReturn(response);

        mockMvc.perform(get("/api/posts/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("제목"));
    }

    @Test
    void 수정하면_200과_수정된_글을_반환한다() throws Exception {
        given(postService.update(eq(1L), any(PostUpdateRequest.class))).willReturn(response);

        mockMvc.perform(put("/api/posts/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
    }

    @Test
    void 수정_요청의_author는_오류_없이_무시된다() throws Exception {
        given(postService.update(eq(1L), any(PostUpdateRequest.class))).willReturn(response);

        mockMvc.perform(put("/api/posts/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "새 제목", "content": "새 본문", "author": "다른사람"}
                                """))
                .andExpect(status().isOk());

        verify(postService).update(1L, new PostUpdateRequest("새 제목", "새 본문"));
    }

    @Test
    void 삭제하면_204를_반환한다() throws Exception {
        mockMvc.perform(delete("/api/posts/1"))
                .andExpect(status().isNoContent());

        verify(postService).delete(1L);
    }

    @Test
    void 없는_글이면_404를_반환한다() throws Exception {
        given(postService.findById(99L)).willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND));

        mockMvc.perform(get("/api/posts/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("게시글을 찾을 수 없습니다."));
    }

    @Test
    void 없는_글을_삭제하면_404를_반환한다() throws Exception {
        willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND)).given(postService).delete(99L);

        mockMvc.perform(delete("/api/posts/99"))
                .andExpect(status().isNotFound());
    }

    @Test
    void 없는_글을_수정하면_404를_반환한다() throws Exception {
        given(postService.update(eq(99L), any(PostUpdateRequest.class)))
                .willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND));

        mockMvc.perform(put("/api/posts/99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isNotFound());
    }

    @Test
    void 작성자가_없으면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("author: 작성자는 필수입니다."));
    }

    @Test
    void 작성자가_20자를_넘으면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "제목", "content": "본문", "author": "%s"}
                                """.formatted("가".repeat(21))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("author: 작성자는 20자 이하여야 합니다."));
    }

    @Test
    void 제목이_비어있으면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": " ", "content": "본문", "author": "작성자"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("title: 제목은 필수입니다."));
    }

    @Test
    void 제목이_100자를_넘으면_400을_반환한다() throws Exception {
        String title = "가".repeat(101);

        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "%s", "content": "본문", "author": "작성자"}
                                """.formatted(title)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("title: 제목은 100자 이하여야 합니다."));
    }

    @Test
    void 본문이_비어있으면_수정도_400을_반환한다() throws Exception {
        mockMvc.perform(put("/api/posts/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "제목", "content": ""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("content: 본문은 필수입니다."));
    }

    @Test
    void 깨진_JSON이면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("요청 본문을 읽을 수 없습니다."));
    }

    @Test
    void id가_숫자가_아니면_400을_반환한다() throws Exception {
        mockMvc.perform(get("/api/posts/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("id: 형식이 올바르지 않습니다."));
    }

    @Test
    void page가_음수면_400을_반환한다() throws Exception {
        mockMvc.perform(get("/api/posts").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("page: 0 이상이어야 합니다."));
    }

    @Test
    void size가_100을_넘으면_400을_반환한다() throws Exception {
        mockMvc.perform(get("/api/posts").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("size: 100 이하여야 합니다."));
    }

    @Test
    void size가_0이면_400을_반환한다() throws Exception {
        mockMvc.perform(get("/api/posts").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("size: 1 이상이어야 합니다."));
    }
}
