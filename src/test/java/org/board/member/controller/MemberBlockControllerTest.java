package org.board.member.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.BlockedMemberResponse;
import org.board.member.service.MemberBlockService;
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

/** 회원 차단(docs/30). */
@WebMvcTest(MemberBlockController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class MemberBlockControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    MemberBlockService memberBlockService;

    @Test
    void 차단과_해제는_204다() throws Exception {
        mockMvc.perform(post("/api/members/7/block")).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/members/7/block")).andExpect(status().isNoContent());

        verify(memberBlockService).block("user@test.com", 7L);
        verify(memberBlockService).unblock("user@test.com", 7L);
    }

    @Test
    void 자기_자신과_숫자가_아닌_id는_400_없는_회원과_탈퇴한_회원은_404_한도를_넘으면_409다() throws Exception {
        willThrow(new BusinessException(ErrorCode.CANNOT_BLOCK_SELF)).given(memberBlockService).block("user@test.com", 1L);
        willThrow(new BusinessException(ErrorCode.MEMBER_NOT_FOUND)).given(memberBlockService).block("user@test.com", 2L);
        willThrow(new BusinessException(ErrorCode.MEMBER_WITHDRAWN)).given(memberBlockService).block("user@test.com", 3L);
        willThrow(new BusinessException(ErrorCode.BLOCK_LIMIT_EXCEEDED)).given(memberBlockService)
                .block("user@test.com", 4L);
        willThrow(new BusinessException(ErrorCode.MEMBER_NOT_FOUND)).given(memberBlockService)
                .unblock("user@test.com", 2L);

        mockMvc.perform(post("/api/members/1/block"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("자기 자신은 차단할 수 없습니다."));
        mockMvc.perform(post("/api/members/2/block")).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/members/3/block"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("탈퇴한 회원입니다."));
        mockMvc.perform(post("/api/members/4/block")).andExpect(status().isConflict());
        mockMvc.perform(delete("/api/members/2/block")).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/members/abc/block")).andExpect(status().isBadRequest());
        mockMvc.perform(delete("/api/members/abc/block")).andExpect(status().isBadRequest());
    }

    @Test
    void 내_차단_목록은_기본_page_0_size_10이고_범위를_벗어나면_400이다() throws Exception {
        LocalDateTime blockedAt = LocalDateTime.of(2026, 12, 1, 9, 0);
        given(memberBlockService.findMine("user@test.com", 0, 10)).willReturn(
                new PageResponse<>(List.of(new BlockedMemberResponse(7L, "차단된", blockedAt)), 0, 10, 1, 1));

        mockMvc.perform(get("/api/members/me/blocks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].memberId").value(7))
                .andExpect(jsonPath("$.content[0].nickname").value("차단된"))
                .andExpect(jsonPath("$.content[0].blockedAt").exists())
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get("/api/members/me/blocks").param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me/blocks").param("size", "101")).andExpect(status().isBadRequest());
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(post("/api/members/7/block")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/members/7/block")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/blocks")).andExpect(status().isUnauthorized());
        verifyNoInteractions(memberBlockService);
    }
}
