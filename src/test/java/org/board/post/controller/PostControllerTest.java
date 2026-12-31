package org.board.post.controller;

import org.board.attachment.dto.AttachmentResponse;
import org.board.board.dto.BoardResponse;
import org.board.global.config.SecurityConfig;
import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.global.exception.RateLimitException;
import org.board.post.domain.PostPeriod;
import org.board.post.domain.PostSort;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostRevisionResponse;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.service.PostService;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PostController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class PostControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    PostService postService;

    private final PostResponse response = new PostResponse(
            1L, new BoardResponse("FREE", "자유", false), "제목", "본문", "작성자", 7L, null, 3, 2, 7, LocalDateTime.now(), LocalDateTime.now(), null, false,
            true, false, true, List.of("spring"),
            List.of(new AttachmentResponse(5L, "cat.png", "image/png", 1024, "/api/attachments/5")), null);
    private final PostSummaryResponse summary = new PostSummaryResponse(
            1L, new BoardResponse("FREE", "자유", false), "제목", "작성자", 7L, null, 3, 2, 7, LocalDateTime.now(), LocalDateTime.now(), null, false, true, true, List.of("spring"));

    @Test
    void 작성하면_201과_생성된_글을_반환한다() throws Exception {
        given(postService.create(eq("user@test.com"), any(PostCreateRequest.class))).willReturn(response);

        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.title").value("제목"))
                .andExpect(jsonPath("$.author").value("작성자"))
                .andExpect(jsonPath("$.authorId").value(7))
                .andExpect(jsonPath("$.board.code").value("FREE"))
                .andExpect(jsonPath("$.board.name").value("자유"));
    }

    @Test
    void 작성_본문에_board가_없거나_20자를_넘으면_400이다() throws Exception {
        mockMvc.perform(post("/api/posts").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("board: 게시판은 필수입니다."));
        mockMvc.perform(post("/api/posts").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "%s", "title": "제목", "content": "본문"}
                                """.formatted("A".repeat(21))))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(postService);
    }

    @Test
    void 멘션이_5명을_넘거나_id가_양수가_아니면_400이다() throws Exception {
        mockMvc.perform(post("/api/posts").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문", "mentionIds": [1, 2, 3, 4, 5, 6]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("mentionIds: 멘션은 5명까지 할 수 있습니다."));
        mockMvc.perform(post("/api/posts").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문", "mentionIds": [-1]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("mentionIds[0]: 멘션할 회원 id가 올바르지 않습니다."));
        mockMvc.perform(post("/api/posts").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문", "mentionIds": ["a"]}
                                """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/posts").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문", "mentionIds": [null]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("mentionIds[0]: 멘션할 회원 id가 올바르지 않습니다."));
        verifyNoInteractions(postService);
    }

    @Test
    void 멘션은_서비스로_그대로_넘긴다() throws Exception {
        given(postService.create(eq("user@test.com"), any(PostCreateRequest.class))).willReturn(response);

        mockMvc.perform(post("/api/posts").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문", "mentionIds": [3, 4]}
                                """))
                .andExpect(status().isCreated());

        verify(postService).create("user@test.com", new PostCreateRequest("FREE", "제목", "본문", List.of(3L, 4L)));
    }

    @Test
    void 공지에_일반_회원이_쓰거나_모르는_게시판이면_403_400이다() throws Exception {
        willThrow(new BusinessException(ErrorCode.ADMIN_ONLY_BOARD)).given(postService)
                .create("user@test.com", new PostCreateRequest("NOTICE", "제목", "본문"));
        willThrow(new BusinessException(ErrorCode.INVALID_BOARD)).given(postService)
                .create("user@test.com", new PostCreateRequest("NONE", "제목", "본문"));

        mockMvc.perform(post("/api/posts").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "NOTICE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("관리자만 글을 쓸 수 있는 게시판입니다."));
        mockMvc.perform(post("/api/posts").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "NONE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("board: 없는 게시판입니다."));
    }

    @Test
    void 목록의_board_파라미터를_넘기고_모르는_게시판은_400이다() throws Exception {
        given(postService.findAll("user@test.com", "QNA", null, null, PostSort.LATEST, 0, 10))
                .willReturn(new PageResponse<>(List.of(summary), 0, 10, 1, 1));
        given(postService.findAll("user@test.com", "NONE", null, null, PostSort.LATEST, 0, 10))
                .willThrow(new BusinessException(ErrorCode.INVALID_BOARD));

        mockMvc.perform(get("/api/posts").param("board", "QNA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].board.code").value("FREE"));
        mockMvc.perform(get("/api/posts").param("board", "NONE")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/posts").param("board", "A".repeat(21))).andExpect(status().isBadRequest());
    }

    @Test
    void 목록은_200과_본문_없는_페이지를_반환한다() throws Exception {
        given(postService.findAll("user@test.com", null, null, null, PostSort.LATEST, 0, 10)).willReturn(new PageResponse<>(List.of(summary), 0, 10, 1, 1));

        mockMvc.perform(get("/api/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.content[0].title").value("제목"))
                .andExpect(jsonPath("$.content[0].content").doesNotExist()) // 본문은 상세 조회에서만
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void 키워드로_검색하면_200과_페이지를_반환한다() throws Exception {
        given(postService.findAll("user@test.com", null, "스프링", null, PostSort.LATEST, 1, 5)).willReturn(new PageResponse<>(List.of(summary), 1, 5, 6, 2));

        mockMvc.perform(get("/api/posts").param("keyword", "스프링").param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalElements").value(6));
    }

    @Test
    void sort로_좋아요순_조회수순을_고를_수_있고_기본은_최신순이다() throws Exception {
        given(postService.findAll("user@test.com", null, null, null, PostSort.LIKES, 0, 10)).willReturn(new PageResponse<>(List.of(summary), 0, 10, 1, 1));
        given(postService.findAll("user@test.com", null, "스프링", null, PostSort.VIEWS, 0, 10)).willReturn(new PageResponse<>(List.of(summary), 0, 10, 1, 1));

        mockMvc.perform(get("/api/posts").param("sort", "likes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].viewCount").value(7));
        mockMvc.perform(get("/api/posts").param("sort", "views").param("keyword", "스프링"))
                .andExpect(status().isOk());
        verify(postService).findAll("user@test.com", null, null, null, PostSort.LIKES, 0, 10);
        verify(postService).findAll("user@test.com", null, "스프링", null, PostSort.VIEWS, 0, 10);
    }

    @Test
    void 모르는_sort_값은_400을_반환한다() throws Exception {
        mockMvc.perform(get("/api/posts").param("sort", "popular"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("sort: latest, likes, views, comments 중 하나여야 합니다."));
        mockMvc.perform(get("/api/posts").param("sort", "LIKES")).andExpect(status().isBadRequest());
    }

    @Test
    @WithAnonymousUser
    void 고정_공지는_로그인_없이_200이고_size_기본값은_3이다() throws Exception {
        given(postService.findNotices(null, 3)).willReturn(List.of(summary));
        given(postService.findNotices(null, 10)).willReturn(List.of());

        mockMvc.perform(get("/api/posts/notices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].board.code").value("FREE"));
        mockMvc.perform(get("/api/posts/notices").param("size", "10")).andExpect(status().isOk());
        verify(postService).findNotices(null, 3);
        verify(postService).findNotices(null, 10);
    }

    @Test
    void 로그인했으면_고정_공지에_로그인한_이메일을_넘기고_liked를_돌려준다() throws Exception {
        given(postService.findNotices("user@test.com", 3)).willReturn(List.of(summary));

        mockMvc.perform(get("/api/posts/notices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].liked").value(true))
                .andExpect(jsonPath("$[0].bookmarked").value(true));
    }

    @Test
    @WithAnonymousUser
    void 인기_글은_로그인_없이_200이고_기본은_일주일_10개다() throws Exception {
        given(postService.findPopular(null, null, PostPeriod.WEEK, 10)).willReturn(List.of(summary));

        mockMvc.perform(get("/api/posts/popular"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].board.code").value("FREE"));
        verify(postService).findPopular(null, null, PostPeriod.WEEK, 10);
    }

    @Test
    void 인기_글은_period와_size를_고를_수_있고_로그인했으면_이메일을_넘긴다() throws Exception {
        mockMvc.perform(get("/api/posts/popular").param("period", "day").param("size", "50"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/popular").param("period", "month").param("size", "1"))
                .andExpect(status().isOk());
        verify(postService).findPopular("user@test.com", null, PostPeriod.DAY, 50);
        verify(postService).findPopular("user@test.com", null, PostPeriod.MONTH, 1);
    }

    @Test
    @WithAnonymousUser
    void 인기_글은_board를_넘기고_없는_게시판이면_400이다() throws Exception {
        given(postService.findPopular(null, "QNA", PostPeriod.WEEK, 10)).willReturn(List.of(summary));
        willThrow(new BusinessException(ErrorCode.INVALID_BOARD)).given(postService)
                .findPopular(null, "NONE", PostPeriod.WEEK, 10);

        mockMvc.perform(get("/api/posts/popular").param("board", "QNA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1));
        mockMvc.perform(get("/api/posts/popular").param("board", "NONE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("board: 없는 게시판입니다."));
    }

    @Test
    void 인기_글의_board가_20자를_넘으면_400이고_모르는_period가_없는_게시판보다_먼저다() throws Exception {
        mockMvc.perform(get("/api/posts/popular").param("board", "A".repeat(21)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("board: 20자 이하여야 합니다."));
        mockMvc.perform(get("/api/posts/popular").param("board", "NONE").param("period", "year"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("period: day, week, month 중 하나여야 합니다."));
        verifyNoInteractions(postService); // 게시판은 서비스에서 확인하므로 period가 먼저 실패하면 부르지 않는다
    }

    @Test
    void 인기_글의_모르는_period나_1에서_50을_벗어난_size는_400이다() throws Exception {
        mockMvc.perform(get("/api/posts/popular").param("period", "year"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("period: day, week, month 중 하나여야 합니다."));
        mockMvc.perform(get("/api/posts/popular").param("period", "DAY")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/posts/popular").param("size", "0")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/posts/popular").param("size", "51"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("size: 50 이하여야 합니다."));
        verifyNoInteractions(postService);
    }

    @Test
    void 고정_공지의_size가_1에서_10을_벗어나면_400이다() throws Exception {
        mockMvc.perform(get("/api/posts/notices").param("size", "0")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/posts/notices").param("size", "11"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("size: 10 이하여야 합니다."));
        verifyNoInteractions(postService);
    }

    @Test
    void 수정_본문에_board가_없으면_옮기지_않도록_null로_넘긴다() throws Exception {
        given(postService.update("user@test.com", 1L, new PostUpdateRequest(null, "새 제목", "새 본문")))
                .willReturn(response);

        mockMvc.perform(put("/api/posts/1").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "새 제목", "content": "새 본문"}
                                """))
                .andExpect(status().isOk());
        verify(postService).update("user@test.com", 1L, new PostUpdateRequest(null, "새 제목", "새 본문"));
    }

    @Test
    void 상세_응답에_viewCount가_포함된다() throws Exception {
        given(postService.findById(eq(1L), any(), any())).willReturn(response);

        mockMvc.perform(get("/api/posts/1"))
                .andExpect(jsonPath("$.viewCount").value(7));
    }

    @Test
    void 키워드가_50자까지는_허용한다() throws Exception {
        String keyword = "가".repeat(50);
        given(postService.findAll("user@test.com", null, keyword, null, PostSort.LATEST, 0, 10)).willReturn(new PageResponse<>(List.of(), 0, 10, 0, 0));

        mockMvc.perform(get("/api/posts").param("keyword", keyword))
                .andExpect(status().isOk());
    }

    @Test
    void 키워드가_50자를_넘으면_400을_반환한다() throws Exception {
        mockMvc.perform(get("/api/posts").param("keyword", "가".repeat(51)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("keyword: 50자 이하여야 합니다."));
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_검색할_수_있다() throws Exception {
        given(postService.findAll(null, null, "스프링", null, PostSort.LATEST, 0, 10)).willReturn(new PageResponse<>(List.of(summary), 0, 10, 1, 1));

        mockMvc.perform(get("/api/posts").param("keyword", "스프링"))
                .andExpect(status().isOk());
    }

    @Test
    void 상세는_200과_글을_반환한다() throws Exception {
        given(postService.findById(eq(1L), any(), any())).willReturn(response);

        mockMvc.perform(get("/api/posts/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("제목"))
                .andExpect(jsonPath("$.liked").value(true))
                .andExpect(jsonPath("$.bookmarked").value(false))
                .andExpect(jsonPath("$.subscribed").value(true));
    }

    @Test
    void 수정하면_200과_수정된_글을_반환한다() throws Exception {
        given(postService.update(eq("user@test.com"), eq(1L), any(PostUpdateRequest.class))).willReturn(response);

        mockMvc.perform(put("/api/posts/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
    }

    @Test
    void 수정_요청의_author는_오류_없이_무시된다() throws Exception {
        given(postService.update(eq("user@test.com"), eq(1L), any(PostUpdateRequest.class))).willReturn(response);

        mockMvc.perform(put("/api/posts/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "새 제목", "content": "새 본문", "author": "다른사람"}
                                """))
                .andExpect(status().isOk());

        verify(postService).update("user@test.com", 1L, new PostUpdateRequest("FREE", "새 제목", "새 본문"));
    }

    @Test
    void 삭제하면_204를_반환한다() throws Exception {
        mockMvc.perform(delete("/api/posts/1"))
                .andExpect(status().isNoContent());

        verify(postService).delete("user@test.com", 1L);
    }

    @Test
    void 없는_글이면_404를_반환한다() throws Exception {
        given(postService.findById(eq(99L), any(), any())).willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND));

        mockMvc.perform(get("/api/posts/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("게시글을 찾을 수 없습니다."));
    }

    @Test
    void 없는_글을_삭제하면_404를_반환한다() throws Exception {
        willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND)).given(postService).delete("user@test.com", 99L);

        mockMvc.perform(delete("/api/posts/99"))
                .andExpect(status().isNotFound());
    }

    @Test
    void 없는_글을_수정하면_404를_반환한다() throws Exception {
        given(postService.update(eq("user@test.com"), eq(99L), any(PostUpdateRequest.class)))
                .willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND));

        mockMvc.perform(put("/api/posts/99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isNotFound());
    }

    @Test
    void 제목이_비어있으면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": " ", "content": "본문"}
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
                                {"board": "FREE", "title": "%s", "content": "본문"}
                                """.formatted(title)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("title: 제목은 100자 이하여야 합니다."));
    }

    @Test
    void 본문은_5000자까지_허용한다() throws Exception {
        given(postService.create(eq("user@test.com"), any(PostCreateRequest.class))).willReturn(response);

        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "%s"}
                                """.formatted("가".repeat(5000))))
                .andExpect(status().isCreated());
    }

    @Test
    void 본문이_5000자를_넘으면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "%s"}
                                """.formatted("가".repeat(5001))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("content: 본문은 5000자 이하여야 합니다."));
        mockMvc.perform(put("/api/posts/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "%s"}
                                """.formatted("가".repeat(5001))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("content: 본문은 5000자 이하여야 합니다."));
    }

    @Test
    void 본문이_비어있으면_수정도_400을_반환한다() throws Exception {
        mockMvc.perform(put("/api/posts/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": ""}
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
    void page가_10000000을_넘으면_400을_반환한다() throws Exception {
        mockMvc.perform(get("/api/posts").param("page", "10000001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("page: 10000000 이하여야 합니다."));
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

    @Test
    @WithAnonymousUser
    void 로그인_없이_작성하면_401을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_수정_삭제하면_401을_반환한다() throws Exception {
        mockMvc.perform(put("/api/posts/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/posts/1")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_조회는_가능하다() throws Exception {
        given(postService.findById(eq(1L), any(), any())).willReturn(response);
        given(postService.findAll(null, null, null, null, PostSort.LATEST, 0, 10)).willReturn(new PageResponse<>(List.of(summary), 0, 10, 1, 1));

        mockMvc.perform(get("/api/posts/1")).andExpect(status().isOk());
        mockMvc.perform(get("/api/posts")).andExpect(status().isOk());
    }

    @Test
    void 남의_글을_수정하면_403을_반환한다() throws Exception {
        given(postService.update(eq("user@test.com"), eq(1L), any(PostUpdateRequest.class)))
                .willThrow(new BusinessException(ErrorCode.FORBIDDEN));

        mockMvc.perform(put("/api/posts/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("권한이 없습니다."));
    }

    @Test
    void 남의_글을_삭제하면_403을_반환한다() throws Exception {
        willThrow(new BusinessException(ErrorCode.FORBIDDEN)).given(postService).delete("user@test.com", 1L);

        mockMvc.perform(delete("/api/posts/1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 좋아요하면_204를_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts/1/likes"))
                .andExpect(status().isNoContent());

        verify(postService).like("user@test.com", 1L);
    }

    @Test
    void 좋아요를_취소하면_204를_반환한다() throws Exception {
        mockMvc.perform(delete("/api/posts/1/likes"))
                .andExpect(status().isNoContent());

        verify(postService).unlike("user@test.com", 1L);
    }

    @Test
    void 없는_글에_좋아요하면_404를_반환한다() throws Exception {
        willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND)).given(postService).like("user@test.com", 99L);
        willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND)).given(postService).unlike("user@test.com", 99L);

        mockMvc.perform(post("/api/posts/99/likes"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
        mockMvc.perform(delete("/api/posts/99/likes"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_좋아요하거나_취소하면_401을_반환한다() throws Exception {
        mockMvc.perform(post("/api/posts/1/likes"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(delete("/api/posts/1/likes"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 글_응답에_likeCount가_포함된다() throws Exception {
        given(postService.findById(eq(1L), any(), any())).willReturn(response);

        mockMvc.perform(get("/api/posts/1"))
                .andExpect(jsonPath("$.likeCount").value(3));
    }

    @Test
    void 수정_이력은_200과_페이지를_반환한다() throws Exception {
        LocalDateTime editedAt = LocalDateTime.of(2026, 12, 1, 9, 30);
        given(postService.findRevisions("user@test.com", 1L, 0, 10)).willReturn(new PageResponse<>(
                List.of(new PostRevisionResponse(5L, "이전 제목", "이전 본문", editedAt)), 0, 10, 1, 1));

        mockMvc.perform(get("/api/posts/1/revisions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.content[0].title").value("이전 제목"))
                .andExpect(jsonPath("$.content[0].content").value("이전 본문"))
                .andExpect(jsonPath("$.content[0].editedAt").value("2026-12-01T09:30:00"))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void 수정_이력의_페이지_값이_범위를_벗어나면_400이다() throws Exception {
        mockMvc.perform(get("/api/posts/1/revisions").param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/posts/1/revisions").param("size", "0")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/posts/1/revisions").param("size", "101")).andExpect(status().isBadRequest());
        verifyNoInteractions(postService);
    }

    @Test
    void 수정_이력을_볼_수_없으면_403_없는_글이면_404다() throws Exception {
        given(postService.findRevisions("user@test.com", 1L, 0, 10))
                .willThrow(new BusinessException(ErrorCode.FORBIDDEN));
        given(postService.findRevisions("user@test.com", 99L, 0, 10))
                .willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND));

        mockMvc.perform(get("/api/posts/1/revisions"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mockMvc.perform(get("/api/posts/99/revisions"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_수정_이력을_보면_401이다() throws Exception {
        mockMvc.perform(get("/api/posts/1/revisions"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        verifyNoInteractions(postService);
    }

    @Test
    void 글_수정이_속도_제한에_걸리면_429와_Retry_After를_준다() throws Exception {
        given(postService.update(eq("user@test.com"), eq(1L), any(PostUpdateRequest.class)))
                .willThrow(new RateLimitException(ErrorCode.POST_EDIT_RATE_LIMITED, 30));

        mockMvc.perform(put("/api/posts/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.message").value("글을 너무 자주 수정했습니다. 잠시 후 다시 시도해 주세요."));
    }
}
