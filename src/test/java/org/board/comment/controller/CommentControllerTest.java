package org.board.comment.controller;

import org.board.comment.domain.CommentSort;
import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.dto.CommentThreadResponse;
import org.board.comment.dto.CommentUpdateRequest;
import org.board.comment.service.CommentService;
import org.board.global.config.SecurityConfig;
import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CommentController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class CommentControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    CommentService commentService;

    private final CommentResponse response = new CommentResponse(
            1L, 10L, null, "댓글", "작성자", 7L, null, false, false, false, 0, false, LocalDateTime.now(), LocalDateTime.now(), null);
    private final CommentThreadResponse thread = new CommentThreadResponse(
            1L, 10L, null, "댓글", "작성자", 7L, null, false, false, false, 0, false, LocalDateTime.now(), LocalDateTime.now(), null, 1, List.of(response));
    private final PageResponse<CommentThreadResponse> page = new PageResponse<>(List.of(thread), 0, 10, 1, 1);

    @Test
    void 작성하면_201과_댓글을_반환한다() throws Exception {
        given(commentService.create(eq("user@test.com"), eq(10L), any(CommentCreateRequest.class))).willReturn(response);

        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.postId").value(10))
                .andExpect(jsonPath("$.authorId").value(7));
    }

    @Test
    void 목록은_기본_page_0_size_10으로_200과_댓글_페이지를_반환한다() throws Exception {
        given(commentService.findAllByPost("user@test.com", 10L, CommentSort.OLDEST, 0, 10)).willReturn(page);

        mockMvc.perform(get("/api/posts/10/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.content[0].content").value("댓글"))
                .andExpect(jsonPath("$.content[0].authorId").value(7))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void 목록은_page와_size를_넘겨받는다() throws Exception {
        given(commentService.findAllByPost("user@test.com", 10L, CommentSort.OLDEST, 2, 5)).willReturn(page);

        mockMvc.perform(get("/api/posts/10/comments").param("page", "2").param("size", "5"))
                .andExpect(status().isOk());

        verify(commentService).findAllByPost("user@test.com", 10L, CommentSort.OLDEST, 2, 5);
    }

    @Test
    void 목록은_sort를_넘겨받고_비우면_오래된_순이다() throws Exception {
        mockMvc.perform(get("/api/posts/10/comments").param("sort", "likes")).andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/10/comments").param("sort", "")).andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/10/comments").param("sort", "oldest")).andExpect(status().isOk());

        verify(commentService).findAllByPost("user@test.com", 10L, CommentSort.LIKES, 0, 10);
        verify(commentService, times(2)).findAllByPost("user@test.com", 10L, CommentSort.OLDEST, 0, 10);
    }

    @Test
    void 목록의_모르는_sort는_400을_반환한다() throws Exception {
        mockMvc.perform(get("/api/posts/10/comments").param("sort", "latest"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("sort: oldest, likes 중 하나여야 합니다."));
        mockMvc.perform(get("/api/posts/10/comments").param("sort", "LIKES")).andExpect(status().isBadRequest());
        verifyNoInteractions(commentService);
    }

    @Test
    void 목록의_page_size가_범위를_벗어나면_400을_반환한다() throws Exception {
        mockMvc.perform(get("/api/posts/10/comments").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("size: 1 이상이어야 합니다."));
        mockMvc.perform(get("/api/posts/10/comments").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("size: 100 이하여야 합니다."));
        mockMvc.perform(get("/api/posts/10/comments").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("page: 0 이상이어야 합니다."));
        mockMvc.perform(get("/api/posts/10/comments").param("page", "10000001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("page: 10000000 이하여야 합니다."));
        mockMvc.perform(get("/api/posts/10/comments").param("size", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("size: 형식이 올바르지 않습니다."));
    }

    @Test
    void 수정하면_200과_수정된_댓글을_반환한다() throws Exception {
        given(commentService.update(eq("user@test.com"), eq(1L), any(CommentUpdateRequest.class))).willReturn(response);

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

        verify(commentService).delete("user@test.com", 1L);
    }

    @Test
    void 없는_게시글에_작성하면_404를_반환한다() throws Exception {
        given(commentService.create(eq("user@test.com"), eq(99L), any(CommentCreateRequest.class)))
                .willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND));

        mockMvc.perform(post("/api/posts/99/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("게시글을 찾을 수 없습니다."));
    }

    @Test
    void 없는_게시글의_목록은_404를_반환한다() throws Exception {
        given(commentService.findAllByPost("user@test.com", 99L, CommentSort.OLDEST, 0, 10)).willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND));

        mockMvc.perform(get("/api/posts/99/comments"))
                .andExpect(status().isNotFound());
    }

    @Test
    void 없는_댓글을_수정하면_404를_반환한다() throws Exception {
        given(commentService.update(eq("user@test.com"), eq(99L), any(CommentUpdateRequest.class)))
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
        willThrow(new BusinessException(ErrorCode.COMMENT_NOT_FOUND)).given(commentService).delete("user@test.com", 99L);

        mockMvc.perform(delete("/api/comments/99"))
                .andExpect(status().isNotFound());
    }

    @Test
    void 본문이_비어있으면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": " "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("content: 본문은 필수입니다."));
    }

    @Test
    void 멘션이_5명을_넘거나_id가_양수가_아니면_400이고_올바르면_그대로_넘긴다() throws Exception {
        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글", "mentionIds": [1, 2, 3, 4, 5, 6]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("mentionIds: 멘션은 5명까지 할 수 있습니다."));
        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글", "mentionIds": [0]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("mentionIds[0]: 멘션할 회원 id가 올바르지 않습니다."));
        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글", "mentionIds": [null]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("mentionIds[0]: 멘션할 회원 id가 올바르지 않습니다."));
        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글", "mentionIds": ["a"]}
                                """))
                .andExpect(status().isBadRequest());

        given(commentService.create(eq("user@test.com"), eq(10L), any(CommentCreateRequest.class))).willReturn(response);
        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글", "mentionIds": [3, 4]}
                                """))
                .andExpect(status().isCreated());
        verify(commentService).create("user@test.com", 10L, new CommentCreateRequest("댓글", null, List.of(3L, 4L)));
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
    void 수정_요청의_author는_오류_없이_무시된다() throws Exception {
        given(commentService.update(eq("user@test.com"), eq(1L), any(CommentUpdateRequest.class))).willReturn(response);

        mockMvc.perform(put("/api/comments/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "새 댓글", "author": "다른사람"}
                                """))
                .andExpect(status().isOk());

        verify(commentService).update("user@test.com", 1L, new CommentUpdateRequest("새 댓글"));
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_작성하면_401을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_목록_조회는_가능하다() throws Exception {
        given(commentService.findAllByPost(null, 10L, CommentSort.OLDEST, 0, 10)).willReturn(page);

        mockMvc.perform(get("/api/posts/10/comments")).andExpect(status().isOk());
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_수정_삭제하면_401을_반환한다() throws Exception {
        mockMvc.perform(put("/api/comments/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/comments/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void 남의_댓글을_수정하면_403을_반환한다() throws Exception {
        given(commentService.update(eq("user@test.com"), eq(1L), any(CommentUpdateRequest.class)))
                .willThrow(new BusinessException(ErrorCode.FORBIDDEN));

        mockMvc.perform(put("/api/comments/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("권한이 없습니다."));
    }

    @Test
    void 남의_댓글을_삭제하면_403을_반환한다() throws Exception {
        willThrow(new BusinessException(ErrorCode.FORBIDDEN)).given(commentService).delete("user@test.com", 1L);

        mockMvc.perform(delete("/api/comments/1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 답글_작성은_parentId를_넘기고_201과_parentId를_반환한다() throws Exception {
        CommentResponse reply = new CommentResponse(
                2L, 10L, 1L, "답글", "작성자", 7L, null, false, false, false, 0, false, LocalDateTime.now(), LocalDateTime.now(), null);
        given(commentService.create(eq("user@test.com"), eq(10L), any(CommentCreateRequest.class))).willReturn(reply);

        mockMvc.perform(post("/api/posts/10/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "답글", "parentId": 1}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parentId").value(1));
        verify(commentService).create("user@test.com", 10L, new CommentCreateRequest("답글", 1L));
    }

    @Test
    void 잘못된_부모면_400이고_없는_부모면_404다() throws Exception {
        given(commentService.create(eq("user@test.com"), eq(10L), any(CommentCreateRequest.class)))
                .willThrow(new BusinessException(ErrorCode.INVALID_PARENT_COMMENT))
                .willThrow(new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
        String body = """
                {"content": "답글", "parentId": 1}
                """;

        mockMvc.perform(post("/api/posts/10/comments").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/posts/10/comments").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    @Test
    void 목록은_답글_수와_답글을_함께_반환한다() throws Exception {
        CommentResponse reply = new CommentResponse(
                2L, 10L, 1L, "답글", "작성자", 7L, null, false, false, false, 0, false, LocalDateTime.now(), LocalDateTime.now(), null);
        CommentThreadResponse withReplies = new CommentThreadResponse(
                1L, 10L, null, "댓글", "작성자", 7L, null, false, false, false, 0, false, LocalDateTime.now(), LocalDateTime.now(), null, 5, List.of(reply));
        given(commentService.findAllByPost("user@test.com", 10L, CommentSort.OLDEST, 0, 10))
                .willReturn(new PageResponse<>(List.of(withReplies), 0, 10, 1, 1));

        mockMvc.perform(get("/api/posts/10/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].replyCount").value(5))
                .andExpect(jsonPath("$.content[0].replies[0].id").value(2))
                .andExpect(jsonPath("$.content[0].replies[0].parentId").value(1));
    }

    @Test
    @WithAnonymousUser
    void 답글_목록은_로그인_없이_조회할_수_있고_기본_page_0_size_10이다() throws Exception {
        CommentResponse reply = new CommentResponse(
                2L, 10L, 1L, "답글", "작성자", 7L, null, false, false, false, 0, false, LocalDateTime.now(), LocalDateTime.now(), null);
        given(commentService.findReplies(null, 1L, 0, 10)).willReturn(new PageResponse<>(List.of(reply), 0, 10, 1, 1));

        mockMvc.perform(get("/api/comments/1/replies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(2))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void 답글_목록은_범위를_벗어난_page와_size면_400이고_없는_댓글이면_404다() throws Exception {
        mockMvc.perform(get("/api/comments/1/replies").param("size", "101")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/comments/1/replies").param("page", "-1")).andExpect(status().isBadRequest());

        given(commentService.findReplies("user@test.com", 999L, 0, 10)).willThrow(new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
        mockMvc.perform(get("/api/comments/999/replies")).andExpect(status().isNotFound());
    }

    @Test
    void 댓글_좋아요와_취소는_204를_반환한다() throws Exception {
        mockMvc.perform(post("/api/comments/1/likes")).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/comments/1/likes")).andExpect(status().isNoContent());

        verify(commentService).like("user@test.com", 1L);
        verify(commentService).unlike("user@test.com", 1L);
    }

    @Test
    void 없거나_가려진_댓글에_좋아요하면_404를_반환한다() throws Exception {
        willThrow(new BusinessException(ErrorCode.COMMENT_NOT_FOUND)).given(commentService).like("user@test.com", 99L);
        willThrow(new BusinessException(ErrorCode.COMMENT_NOT_FOUND)).given(commentService).unlike("user@test.com", 99L);

        mockMvc.perform(post("/api/comments/99/likes")).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/comments/99/likes")).andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_댓글_좋아요_취소하면_401을_반환한다() throws Exception {
        mockMvc.perform(post("/api/comments/1/likes")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/comments/1/likes")).andExpect(status().isUnauthorized());
    }

    @Test
    void 댓글_목록에_좋아요_수와_내가_눌렀는지가_들어간다() throws Exception {
        CommentResponse reply = new CommentResponse(
                2L, 10L, 1L, "답글", "작성자", 7L, null, false, false, false, 3, true, LocalDateTime.now(), LocalDateTime.now(), null);
        CommentThreadResponse liked = new CommentThreadResponse(
                1L, 10L, null, "댓글", "작성자", 7L, null, false, false, false, 5, true, LocalDateTime.now(), LocalDateTime.now(), null,
                1, List.of(reply));
        given(commentService.findAllByPost("user@test.com", 10L, CommentSort.OLDEST, 0, 10))
                .willReturn(new PageResponse<>(List.of(liked), 0, 10, 1, 1));

        mockMvc.perform(get("/api/posts/10/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].likeCount").value(5))
                .andExpect(jsonPath("$.content[0].replies[0].likeCount").value(3))
                .andExpect(jsonPath("$.content[0].liked").value(true))
                .andExpect(jsonPath("$.content[0].replies[0].liked").value(true));
    }

    @Test
    void 댓글_목록에_수정_시각이_들어가고_고친_적_없으면_null이다() throws Exception {
        CommentResponse reply = new CommentResponse(
                2L, 10L, 1L, "답글", "작성자", 7L, null, false, false, false, 0, false, LocalDateTime.now(), LocalDateTime.now(),
                LocalDateTime.of(2026, 1, 2, 3, 4, 5));
        CommentThreadResponse untouched = new CommentThreadResponse(
                1L, 10L, null, "댓글", "작성자", 7L, null, false, false, false, 0, false, LocalDateTime.now(), LocalDateTime.now(), null,
                1, List.of(reply));
        given(commentService.findAllByPost("user@test.com", 10L, CommentSort.OLDEST, 0, 10))
                .willReturn(new PageResponse<>(List.of(untouched), 0, 10, 1, 1));

        mockMvc.perform(get("/api/posts/10/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].editedAt").value(nullValue()))
                .andExpect(jsonPath("$.content[0].replies[0].editedAt").value("2026-01-02T03:04:05"));
    }
}
