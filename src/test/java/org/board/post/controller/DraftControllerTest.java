package org.board.post.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.global.exception.InvalidDraftException;
import org.board.post.dto.DraftRequest;
import org.board.post.dto.DraftResponse;
import org.board.post.dto.DraftSummaryResponse;
import org.board.post.service.DraftService;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 임시 저장(docs/35). */
@WebMvcTest(DraftController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class DraftControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    DraftService draftService;

    private final LocalDateTime now = LocalDateTime.of(2026, 12, 10, 9, 0);
    private final DraftResponse response = new DraftResponse(1L, "FREE", "제목", "본문", now, now);

    @Test
    void 저장하면_201과_임시_글을_돌려준다() throws Exception {
        given(draftService.create("user@test.com", new DraftRequest(null, "제목", null))).willReturn(response);

        mockMvc.perform(post("/api/drafts").contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"제목\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.board").value("FREE"))
                .andExpect(jsonPath("$.content").value("본문"));
    }

    @Test
    void 길이를_넘으면_400이다() throws Exception {
        mockMvc.perform(post("/api/drafts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"" + "가".repeat(101) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("title: 제목은 100자 이하여야 합니다."));
        mockMvc.perform(put("/api/drafts/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"board\": \"" + "a".repeat(21) + "\", \"title\": \"t\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(draftService);
    }

    @Test
    void 제목과_본문이_모두_비면_400이다() throws Exception {
        willThrow(new BusinessException(ErrorCode.EMPTY_DRAFT)).given(draftService).create(eq("user@test.com"), any());

        mockMvc.perform(post("/api/drafts").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("title: 제목이나 본문 중 하나는 있어야 합니다."));
    }

    @Test
    void 한도를_넘으면_409다() throws Exception {
        willThrow(new BusinessException(ErrorCode.DRAFT_LIMIT_EXCEEDED)).given(draftService)
                .create(eq("user@test.com"), any());

        mockMvc.perform(post("/api/drafts").contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"t\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("임시 저장은 20개까지 할 수 있습니다."));
    }

    @Test
    void 목록은_200이고_페이지_값이_범위를_벗어나면_400이다() throws Exception {
        given(draftService.findMine("user@test.com", 0, 10))
                .willReturn(new PageResponse<>(List.of(new DraftSummaryResponse(1L, null, "제목", now)), 0, 10, 1, 1));

        mockMvc.perform(get("/api/drafts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("제목"));
        mockMvc.perform(get("/api/drafts").param("size", "101")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/drafts").param("page", "-1")).andExpect(status().isBadRequest());
        verify(draftService).findMine("user@test.com", 0, 10);
    }

    @Test
    void 보기_수정은_200_삭제는_204다() throws Exception {
        given(draftService.find("user@test.com", 1L)).willReturn(response);
        given(draftService.update("user@test.com", 1L, new DraftRequest("FREE", "제목", "본문"))).willReturn(response);

        mockMvc.perform(get("/api/drafts/1")).andExpect(status().isOk()).andExpect(jsonPath("$.title").value("제목"));
        mockMvc.perform(put("/api/drafts/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"board\": \"FREE\", \"title\": \"제목\", \"content\": \"본문\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/drafts/1")).andExpect(status().isNoContent());
        verify(draftService).delete("user@test.com", 1L);
    }

    @Test
    void 없거나_남의_임시_글은_404다() throws Exception {
        willThrow(new BusinessException(ErrorCode.DRAFT_NOT_FOUND)).given(draftService).find("user@test.com", 2L);

        mockMvc.perform(get("/api/drafts/2"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("임시 글을 찾을 수 없습니다."));
    }

    @Test
    void 게시는_201이고_입력값이_모자라면_400이다() throws Exception {
        willThrow(new InvalidDraftException("board", "게시판은 필수입니다.")).given(draftService)
                .publish("user@test.com", 2L);

        mockMvc.perform(post("/api/drafts/1/publish")).andExpect(status().isCreated());
        verify(draftService).publish("user@test.com", 1L);
        mockMvc.perform(post("/api/drafts/2/publish"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("board: 게시판은 필수입니다."));
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(get("/api/drafts")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/drafts/1/publish")).andExpect(status().isUnauthorized());
        verifyNoInteractions(draftService);
    }
}
