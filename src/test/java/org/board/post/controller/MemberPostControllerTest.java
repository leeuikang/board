package org.board.post.controller;

import org.board.board.dto.BoardResponse;
import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.post.dto.MemberPostsResponse;
import org.board.post.dto.PostSummaryResponse;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 회원 글 목록(docs/27). 로그인 없이 부를 수 있다. */
@WebMvcTest(MemberPostController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithAnonymousUser
class MemberPostControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    PostService postService;

    @Test
    void 로그인_없이_닉네임과_글_페이지를_돌려준다() throws Exception {
        PostSummaryResponse post = new PostSummaryResponse(1L, new BoardResponse("NOTICE", "공지", true), "제목",
                "작성자", 7L, null, 3, 2, 5, LocalDateTime.now(), LocalDateTime.now(), null, false, false, false, List.of());
        given(postService.findByMember(null, 7L, 1, 5)).willReturn(
                new MemberPostsResponse("작성자", new PageResponse<>(List.of(post), 1, 5, 6, 2)));

        mockMvc.perform(get("/api/members/7/posts").param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("작성자"))
                .andExpect(jsonPath("$.posts.content[0].id").value(1))
                .andExpect(jsonPath("$.posts.content[0].authorId").value(7))
                .andExpect(jsonPath("$.posts.content[0].board.code").value("NOTICE"))
                .andExpect(jsonPath("$.posts.page").value(1))
                .andExpect(jsonPath("$.posts.totalElements").value(6));
    }

    @Test
    void 기본값은_첫_페이지_10개다() throws Exception {
        given(postService.findByMember(null, 7L, 0, 10))
                .willReturn(new MemberPostsResponse("작성자", new PageResponse<>(List.of(), 0, 10, 0, 0)));

        mockMvc.perform(get("/api/members/7/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.posts.content").isEmpty());

        verify(postService).findByMember(null, 7L, 0, 10);
    }

    @Test
    void 페이지_값이_범위를_벗어나면_400이다() throws Exception {
        mockMvc.perform(get("/api/members/7/posts").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("page: 0 이상이어야 합니다."));
        mockMvc.perform(get("/api/members/7/posts").param("size", "0")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/7/posts").param("size", "101")).andExpect(status().isBadRequest());

        verifyNoInteractions(postService);
    }

    @Test
    @WithMockUser(username = "viewer@test.com")
    void 로그인했으면_내_이메일을_넘겨_차단한_회원의_글을_뺀다() throws Exception {
        given(postService.findByMember("viewer@test.com", 7L, 0, 10))
                .willReturn(new MemberPostsResponse("작성자", new PageResponse<>(List.of(), 0, 10, 0, 0)));

        mockMvc.perform(get("/api/members/7/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.posts.totalElements").value(0));
        verify(postService).findByMember("viewer@test.com", 7L, 0, 10);
    }

    @Test
    void 없는_회원과_탈퇴한_회원은_404다() throws Exception {
        given(postService.findByMember(null, 8L, 0, 10)).willThrow(new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        given(postService.findByMember(null, 9L, 0, 10)).willThrow(new BusinessException(ErrorCode.MEMBER_WITHDRAWN));

        mockMvc.perform(get("/api/members/8/posts"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("회원을 찾을 수 없습니다."));
        mockMvc.perform(get("/api/members/9/posts"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("탈퇴한 회원입니다."));
    }
}
