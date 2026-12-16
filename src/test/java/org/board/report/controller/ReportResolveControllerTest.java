package org.board.report.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.report.dto.ReportResolveRequest;
import org.board.report.dto.ReportResolveResponse;
import org.board.report.dto.ReportResolveResponse.Suspension;
import org.board.report.service.ReportResolveService;
import org.board.report.service.ReportService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 신고 승인(docs/41). */
@WebMvcTest(AdminReportController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "admin@test.com")
class ReportResolveControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    ReportService reportService;

    @MockitoBean
    ReportResolveService reportResolveService;

    private ResultActions resolvePost(String body) throws Exception {
        return mockMvc.perform(post("/api/admin/reports/posts/1/resolve")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions resolveComment(String body) throws Exception {
        return mockMvc.perform(post("/api/admin/reports/comments/2/resolve")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 승인하면_200과_결과다() throws Exception {
        given(reportResolveService.resolve(anyString(), anyLong(), any())).willReturn(new ReportResolveResponse(
                3, Suspension.APPLIED, Instant.parse("2026-12-23T10:00:00Z")));
        given(reportResolveService.resolveComment(anyString(), anyLong(), any()))
                .willReturn(new ReportResolveResponse(1, Suspension.NONE, null));

        resolvePost("""
                {"suspendDays": 7, "reason": "광고 도배"}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedCount").value(3))
                .andExpect(jsonPath("$.suspension").value("APPLIED"))
                .andExpect(jsonPath("$.suspendedUntil").value("2026-12-23T10:00:00Z"));
        resolveComment("{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedCount").value(1))
                .andExpect(jsonPath("$.suspension").value("NONE"))
                .andExpect(jsonPath("$.suspendedUntil").doesNotExist());

        verify(reportResolveService).resolve("admin@test.com", 1L, new ReportResolveRequest(7, "광고 도배"));
        verify(reportResolveService).resolveComment("admin@test.com", 2L, new ReportResolveRequest(null, null));
    }

    @Test
    void 정지_기간이_범위_밖이거나_사유가_200자를_넘으면_400이다() throws Exception {
        resolvePost("""
                {"suspendDays": 0, "reason": "사유"}
                """).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("suspendDays: 정지 기간은 1일 이상이어야 합니다."));
        resolveComment("""
                {"suspendDays": 366, "reason": "사유"}
                """).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("suspendDays: 정지 기간은 365일 이하여야 합니다."));
        resolvePost("""
                {"suspendDays": 7, "reason": "%s"}
                """.formatted("가".repeat(201))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("reason: 정지 사유는 200자 이하여야 합니다."));

        verifyNoInteractions(reportResolveService);
    }

    @Test
    void 본문이_없으면_400이다() throws Exception {
        mockMvc.perform(post("/api/admin/reports/posts/1/resolve")).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/admin/reports/comments/2/resolve")).andExpect(status().isBadRequest());

        verifyNoInteractions(reportResolveService);
    }

    @Test
    void 서비스_오류는_정해진_상태_코드가_된다() throws Exception {
        willThrow(new BusinessException(ErrorCode.FORBIDDEN))
                .given(reportResolveService).resolve(anyString(), anyLong(), any());
        resolvePost("{}").andExpect(status().isForbidden());

        willThrow(new BusinessException(ErrorCode.SUSPEND_REASON_REQUIRED))
                .given(reportResolveService).resolve(anyString(), anyLong(), any());
        resolvePost("""
                {"suspendDays": 7}
                """).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("reason: 정지하려면 사유가 필요합니다."));

        willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND))
                .given(reportResolveService).resolve(anyString(), anyLong(), any());
        resolvePost("{}").andExpect(status().isNotFound());

        willThrow(new BusinessException(ErrorCode.NO_PENDING_REPORTS))
                .given(reportResolveService).resolve(anyString(), anyLong(), any());
        resolvePost("{}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("처리되지 않은 신고가 없습니다."));

        willThrow(new BusinessException(ErrorCode.CANNOT_SUSPEND_ADMIN))
                .given(reportResolveService).resolveComment(anyString(), anyLong(), any());
        resolveComment("""
                {"suspendDays": 7, "reason": "사유"}
                """).andExpect(status().isForbidden());

        willThrow(new BusinessException(ErrorCode.COMMENT_NOT_FOUND))
                .given(reportResolveService).resolveComment(anyString(), anyLong(), any());
        resolveComment("{}").andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_401이다() throws Exception {
        resolvePost("{}").andExpect(status().isUnauthorized());
        resolveComment("{}").andExpect(status().isUnauthorized());

        verifyNoInteractions(reportResolveService);
    }
}
