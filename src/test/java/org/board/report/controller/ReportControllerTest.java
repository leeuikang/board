package org.board.report.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.report.domain.ReportReason;
import org.board.report.dto.ReportCreateRequest;
import org.board.report.dto.ReportedPostResponse;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({ReportController.class, AdminReportController.class})
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class ReportControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    ReportService reportService;

    @MockitoBean
    ReportResolveService reportResolveService; // AdminReportController가 함께 쓴다(docs/41)

    private void report(String body, int expectedStatus) throws Exception {
        mockMvc.perform(post("/api/posts/1/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().is(expectedStatus));
    }

    @Test
    void 신고하면_204다() throws Exception {
        report("""
                {"reason": "SPAM", "detail": "광고"}
                """, 204);

        verify(reportService).report("user@test.com", 1L, new ReportCreateRequest(ReportReason.SPAM, "광고"));
    }

    @Test
    void 사유가_없거나_목록에_없거나_설명이_200자를_넘으면_400이다() throws Exception {
        report("{}", 400);
        report("""
                {"reason": "HATE"}
                """, 400);
        mockMvc.perform(post("/api/posts/1/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "ETC", "detail": "%s"}
                                """.formatted("가".repeat(201))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("detail: 설명은 200자 이하여야 합니다."));

        verifyNoInteractions(reportService);
    }

    @Test
    void 서비스_오류는_정해진_상태_코드가_된다() throws Exception {
        String body = """
                {"reason": "ETC"}
                """;
        willThrow(new BusinessException(ErrorCode.REPORT_DETAIL_REQUIRED))
                .given(reportService).report(anyString(), anyLong(), any());
        report(body, 400);

        willThrow(new BusinessException(ErrorCode.CANNOT_REPORT_OWN_POST))
                .given(reportService).report(anyString(), anyLong(), any());
        report(body, 400);

        willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND))
                .given(reportService).report(anyString(), anyLong(), any());
        report(body, 404);

        willThrow(new BusinessException(ErrorCode.ALREADY_REPORTED))
                .given(reportService).report(anyString(), anyLong(), any());
        mockMvc.perform(post("/api/posts/1/reports").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이미 신고한 글입니다."));
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_신고_목록_기각_모두_401이다() throws Exception {
        report("""
                {"reason": "SPAM"}
                """, 401);
        mockMvc.perform(get("/api/admin/reports")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/admin/reports/posts/1/dismiss")).andExpect(status().isUnauthorized());

        verifyNoInteractions(reportService);
    }

    @Test
    void 신고_목록은_200과_글_단위_페이지다() throws Exception {
        LocalDateTime at = LocalDateTime.of(2026, 11, 25, 10, 0);
        ReportedPostResponse row = new ReportedPostResponse(7L, "스팸 글", "작성자", 2,
                Map.of(ReportReason.SPAM, 2L, ReportReason.ABUSE, 0L, ReportReason.ILLEGAL, 0L, ReportReason.ETC, 0L), at, true);
        given(reportService.findPending("user@test.com", 1, 5)).willReturn(new PageResponse<>(List.of(row), 1, 5, 6, 2));

        mockMvc.perform(get("/api/admin/reports").param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].postId").value(7))
                .andExpect(jsonPath("$.content[0].title").value("스팸 글"))
                .andExpect(jsonPath("$.content[0].author").value("작성자"))
                .andExpect(jsonPath("$.content[0].reportCount").value(2))
                .andExpect(jsonPath("$.content[0].reasonCounts.SPAM").value(2))
                .andExpect(jsonPath("$.content[0].lastReportedAt").value("2026-11-25T10:00:00"))
                .andExpect(jsonPath("$.content[0].hidden").value(true))
                .andExpect(jsonPath("$.totalElements").value(6));
    }

    @Test
    void 관리자가_아니면_403_페이지_값이_잘못되면_400이다() throws Exception {
        given(reportService.findPending(anyString(), anyInt(), anyInt()))
                .willThrow(new BusinessException(ErrorCode.FORBIDDEN));
        willThrow(new BusinessException(ErrorCode.FORBIDDEN)).given(reportService).dismiss(anyString(), anyLong());

        mockMvc.perform(get("/api/admin/reports")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/reports/posts/1/dismiss")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/reports").param("size", "101")).andExpect(status().isBadRequest());
    }

    @Test
    void 기각하면_204_없는_글이면_404다() throws Exception {
        mockMvc.perform(post("/api/admin/reports/posts/1/dismiss")).andExpect(status().isNoContent());
        verify(reportService).dismiss(eq("user@test.com"), eq(1L));

        willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND)).given(reportService).dismiss(anyString(), eq(2L));
        mockMvc.perform(post("/api/admin/reports/posts/2/dismiss")).andExpect(status().isNotFound());
    }
}
