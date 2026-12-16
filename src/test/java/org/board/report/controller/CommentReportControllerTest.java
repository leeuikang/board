package org.board.report.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.report.domain.ReportReason;
import org.board.report.dto.ReportCreateRequest;
import org.board.report.dto.ReportedCommentResponse;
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
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 댓글 신고(docs/17)의 상태 코드. */
@WebMvcTest({ReportController.class, AdminReportController.class})
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class CommentReportControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    ReportService reportService;

    @MockitoBean
    ReportResolveService reportResolveService; // AdminReportController가 함께 쓴다(docs/41)

    private int report(String body) throws Exception {
        return mockMvc.perform(post("/api/comments/1/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void 신고하면_204다() throws Exception {
        org.assertj.core.api.Assertions.assertThat(report("""
                {"reason": "SPAM", "detail": "광고"}
                """)).isEqualTo(204);

        verify(reportService).reportComment("user@test.com", 1L, new ReportCreateRequest(ReportReason.SPAM, "광고"));
    }

    @Test
    void 사유가_없거나_목록에_없거나_설명이_200자를_넘으면_400이다() throws Exception {
        org.assertj.core.api.Assertions.assertThat(report("{}")).isEqualTo(400);
        org.assertj.core.api.Assertions.assertThat(report("""
                {"reason": "HATE"}
                """)).isEqualTo(400);
        org.assertj.core.api.Assertions.assertThat(report("""
                {"reason": "ETC", "detail": "%s"}
                """.formatted("가".repeat(201)))).isEqualTo(400);

        verifyNoInteractions(reportService);
    }

    @Test
    void 서비스_오류는_정해진_상태_코드가_된다() throws Exception {
        String body = """
                {"reason": "SPAM"}
                """;
        willThrow(new BusinessException(ErrorCode.CANNOT_REPORT_OWN_COMMENT))
                .given(reportService).reportComment(anyString(), anyLong(), any());
        org.assertj.core.api.Assertions.assertThat(report(body)).isEqualTo(400);

        willThrow(new BusinessException(ErrorCode.COMMENT_NOT_FOUND))
                .given(reportService).reportComment(anyString(), anyLong(), any());
        org.assertj.core.api.Assertions.assertThat(report(body)).isEqualTo(404);

        willThrow(new BusinessException(ErrorCode.ALREADY_REPORTED_COMMENT))
                .given(reportService).reportComment(anyString(), anyLong(), any());
        mockMvc.perform(post("/api/comments/1/reports").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이미 신고한 댓글입니다."));
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_신고_목록_기각_모두_401이다() throws Exception {
        org.assertj.core.api.Assertions.assertThat(report("""
                {"reason": "SPAM"}
                """)).isEqualTo(401);
        mockMvc.perform(get("/api/admin/reports/comments")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/admin/reports/comments/1/dismiss")).andExpect(status().isUnauthorized());

        verifyNoInteractions(reportService);
    }

    @Test
    void 신고_목록은_200과_댓글_단위_페이지다() throws Exception {
        LocalDateTime at = LocalDateTime.of(2026, 11, 26, 10, 0);
        ReportedCommentResponse row = new ReportedCommentResponse(7L, 3L, "스팸 댓글", "작성자", 2,
                Map.of(ReportReason.SPAM, 2L, ReportReason.ABUSE, 0L, ReportReason.ILLEGAL, 0L, ReportReason.ETC, 0L), at, true);
        given(reportService.findPendingComments("user@test.com", 1, 5))
                .willReturn(new PageResponse<>(List.of(row), 1, 5, 6, 2));

        mockMvc.perform(get("/api/admin/reports/comments").param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].commentId").value(7))
                .andExpect(jsonPath("$.content[0].postId").value(3))
                .andExpect(jsonPath("$.content[0].content").value("스팸 댓글"))
                .andExpect(jsonPath("$.content[0].reportCount").value(2))
                .andExpect(jsonPath("$.content[0].reasonCounts.SPAM").value(2))
                .andExpect(jsonPath("$.content[0].lastReportedAt").value("2026-11-26T10:00:00"))
                .andExpect(jsonPath("$.content[0].hidden").value(true))
                .andExpect(jsonPath("$.totalElements").value(6));
    }

    @Test
    void 관리자가_아니면_403_페이지_값이_잘못되면_400이다() throws Exception {
        given(reportService.findPendingComments(anyString(), anyInt(), anyInt()))
                .willThrow(new BusinessException(ErrorCode.FORBIDDEN));
        mockMvc.perform(get("/api/admin/reports/comments")).andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/reports/comments").param("size", "101")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/admin/reports/comments").param("page", "-1")).andExpect(status().isBadRequest());
    }

    @Test
    void 기각은_204이고_관리자가_아니면_403_없는_댓글이면_404다() throws Exception {
        mockMvc.perform(post("/api/admin/reports/comments/7/dismiss")).andExpect(status().isNoContent());
        verify(reportService).dismissComment("user@test.com", 7L);

        willThrow(new BusinessException(ErrorCode.FORBIDDEN)).given(reportService).dismissComment(anyString(), anyLong());
        mockMvc.perform(post("/api/admin/reports/comments/7/dismiss")).andExpect(status().isForbidden());

        willThrow(new BusinessException(ErrorCode.COMMENT_NOT_FOUND)).given(reportService).dismissComment(anyString(), anyLong());
        mockMvc.perform(post("/api/admin/reports/comments/7/dismiss")).andExpect(status().isNotFound());
    }
}
