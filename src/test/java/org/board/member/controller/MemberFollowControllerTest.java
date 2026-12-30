package org.board.member.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.FollowedMemberResponse;
import org.board.member.service.MemberFollowService;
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

/** 회원 팔로우(docs/60). */
@WebMvcTest(MemberFollowController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class MemberFollowControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    MemberFollowService memberFollowService;

    @Test
    void 팔로우와_취소는_204다() throws Exception {
        mockMvc.perform(post("/api/members/7/follow")).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/members/7/follow")).andExpect(status().isNoContent());

        verify(memberFollowService).follow("user@test.com", 7L);
        verify(memberFollowService).unfollow("user@test.com", 7L);
    }

    @Test
    void 오류마다_정한_상태_코드다() throws Exception {
        willThrow(new BusinessException(ErrorCode.CANNOT_FOLLOW_SELF)).given(memberFollowService)
                .follow("user@test.com", 1L);
        willThrow(new BusinessException(ErrorCode.MEMBER_NOT_FOUND)).given(memberFollowService)
                .follow("user@test.com", 2L);
        willThrow(new BusinessException(ErrorCode.CANNOT_FOLLOW_BLOCKED)).given(memberFollowService)
                .follow("user@test.com", 3L);
        willThrow(new BusinessException(ErrorCode.FOLLOW_LIMIT_EXCEEDED)).given(memberFollowService)
                .follow("user@test.com", 4L);
        willThrow(new BusinessException(ErrorCode.MEMBER_WITHDRAWN)).given(memberFollowService)
                .unfollow("user@test.com", 2L);

        mockMvc.perform(post("/api/members/1/follow"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("자기 자신은 팔로우할 수 없습니다."));
        mockMvc.perform(post("/api/members/2/follow")).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/members/3/follow")).andExpect(status().isConflict());
        mockMvc.perform(post("/api/members/4/follow")).andExpect(status().isConflict());
        mockMvc.perform(delete("/api/members/2/follow")).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/members/abc/follow")).andExpect(status().isBadRequest());
        mockMvc.perform(delete("/api/members/abc/follow")).andExpect(status().isBadRequest());
    }

    @Test
    void 내_팔로우_목록은_기본_page_0_size_10이고_범위를_벗어나면_400이다() throws Exception {
        LocalDateTime followedAt = LocalDateTime.of(2026, 12, 1, 9, 0);
        given(memberFollowService.findMine("user@test.com", 0, 10)).willReturn(new PageResponse<>(
                List.of(new FollowedMemberResponse(7L, "상대", "/image", followedAt)), 0, 10, 1, 1));

        mockMvc.perform(get("/api/members/me/following"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].memberId").value(7))
                .andExpect(jsonPath("$.content[0].nickname").value("상대"))
                .andExpect(jsonPath("$.content[0].profileImageUrl").value("/image"))
                .andExpect(jsonPath("$.content[0].followedAt").exists())
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get("/api/members/me/following").param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me/following").param("size", "101")).andExpect(status().isBadRequest());
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(post("/api/members/7/follow")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/members/7/follow")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/following")).andExpect(status().isUnauthorized());
        verifyNoInteractions(memberFollowService);
    }
}
