package org.board.post.controller;

import org.board.board.dto.BoardResponse;
import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.post.dto.SubscribedPostResponse;
import org.board.post.service.PostSubscriptionService;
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

/** 글 구독(docs/61)의 상태 코드. */
@WebMvcTest(PostSubscriptionController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class PostSubscriptionControllerTest {

    static final String LIST = "/api/members/me/subscriptions";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    PostSubscriptionService postSubscriptionService;

    @Test
    void 구독과_취소는_204다() throws Exception {
        mockMvc.perform(post("/api/posts/1/subscription")).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/posts/1/subscription")).andExpect(status().isNoContent());

        verify(postSubscriptionService).subscribe("user@test.com", 1L);
        verify(postSubscriptionService).unsubscribe("user@test.com", 1L);
    }

    @Test
    void 내_글은_400_없는_글은_404_한도를_넘으면_409다() throws Exception {
        willThrow(new BusinessException(ErrorCode.CANNOT_SUBSCRIBE_OWN_POST))
                .given(postSubscriptionService).subscribe("user@test.com", 1L);
        willThrow(new BusinessException(ErrorCode.SUBSCRIPTION_LIMIT_EXCEEDED))
                .given(postSubscriptionService).subscribe("user@test.com", 2L);
        willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND))
                .given(postSubscriptionService).subscribe("user@test.com", 999L);
        willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND))
                .given(postSubscriptionService).unsubscribe("user@test.com", 999L);

        mockMvc.perform(post("/api/posts/1/subscription")).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/posts/2/subscription")).andExpect(status().isConflict());
        mockMvc.perform(post("/api/posts/999/subscription")).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/posts/999/subscription")).andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_구독_취소_목록_모두_401이다() throws Exception {
        mockMvc.perform(post("/api/posts/1/subscription")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/posts/1/subscription")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(LIST)).andExpect(status().isUnauthorized());

        verifyNoInteractions(postSubscriptionService);
    }

    @Test
    void 내_구독_목록은_200과_구독한_시각을_담은_페이지다() throws Exception {
        LocalDateTime at = LocalDateTime.of(2026, 12, 31, 10, 0);
        SubscribedPostResponse row = new SubscribedPostResponse(1L, new BoardResponse("FREE", "자유", false), "제목",
                "작성자", 7L, null, 3, 2, 7, at, at, null, at.plusHours(1), true, false, List.of("spring"));
        given(postSubscriptionService.findMine("user@test.com", 1, 5))
                .willReturn(new PageResponse<>(List.of(row), 1, 5, 6, 2));

        mockMvc.perform(get(LIST).param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.content[0].subscribedAt").value("2026-12-31T11:00:00"))
                .andExpect(jsonPath("$.content[0].liked").value(true))
                .andExpect(jsonPath("$.content[0].bookmarked").value(false))
                .andExpect(jsonPath("$.totalElements").value(6));
    }

    @Test
    void 내_구독_목록은_기본_page_0_size_10이고_범위를_벗어나면_400이다() throws Exception {
        given(postSubscriptionService.findMine("user@test.com", 0, 10))
                .willReturn(new PageResponse<>(List.of(), 0, 10, 0, 0));

        mockMvc.perform(get(LIST)).andExpect(status().isOk());
        verify(postSubscriptionService).findMine("user@test.com", 0, 10);
        mockMvc.perform(get(LIST).param("size", "101")).andExpect(status().isBadRequest());
        mockMvc.perform(get(LIST).param("page", "-1")).andExpect(status().isBadRequest());
    }
}
