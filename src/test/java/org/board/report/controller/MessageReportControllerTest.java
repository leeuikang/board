package org.board.report.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.report.domain.ReportReason;
import org.board.report.dto.ReportCreateRequest;
import org.board.report.dto.ReportResolveRequest;
import org.board.report.dto.ReportResolveResponse;
import org.board.report.dto.ReportedMessageResponse;
import org.board.report.service.MessageReportService;
import org.board.report.service.ReportResolveService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.List;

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

/** 쪽지 신고(docs/57)의 요청 검증과 상태 코드. */
@WebMvcTest(MessageReportController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class MessageReportControllerTest {

    private static final String ADMIN_URL = "/api/admin/reports/messages";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    MessageReportService messageReportService;

    @MockitoBean
    ReportResolveService reportResolveService;

    private ResultActions postJson(String url, String body) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 신고하면_204다() throws Exception {
        postJson("/api/messages/1/reports", "{\"reason\": \"ABUSE\", \"detail\": \"욕설\"}")
                .andExpect(status().isNoContent());

        verify(messageReportService).report("user@test.com", 1L, new ReportCreateRequest(ReportReason.ABUSE, "욕설"));
    }

    @Test
    void 요청_값이_잘못되면_400이다() throws Exception {
        postJson("/api/messages/1/reports", "{}").andExpect(status().isBadRequest());
        postJson("/api/messages/1/reports", "{\"reason\": \"HATE\"}").andExpect(status().isBadRequest());
        postJson("/api/messages/1/reports", "{\"reason\": \"SPAM\", \"detail\": \"" + "가".repeat(201) + "\"}")
                .andExpect(status().isBadRequest());
        postJson("/api/messages/abc/reports", "{\"reason\": \"SPAM\"}").andExpect(status().isBadRequest());
        mockMvc.perform(get(ADMIN_URL).param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get(ADMIN_URL).param("size", "101")).andExpect(status().isBadRequest());
        postJson(ADMIN_URL + "/1/resolve", "{\"suspendDays\": 0, \"reason\": \"사유\"}").andExpect(status().isBadRequest());
        postJson(ADMIN_URL + "/1/resolve", "{\"suspendDays\": 366, \"reason\": \"사유\"}").andExpect(status().isBadRequest());

        verifyNoInteractions(messageReportService, reportResolveService);
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {"REPORT_DETAIL_REQUIRED", "MESSAGE_NOT_FOUND", "ALREADY_REPORTED_MESSAGE"})
    void 신고의_서비스_오류는_정해진_상태_코드가_된다(ErrorCode code) throws Exception {
        willThrow(new BusinessException(code)).given(messageReportService).report(anyString(), anyLong(), any());

        postJson("/api/messages/1/reports", "{\"reason\": \"ETC\"}").andExpect(status().is(code.getStatus().value()));
    }

    @Test
    void 목록은_200과_신고된_쪽지_페이지다() throws Exception {
        LocalDateTime at = LocalDateTime.of(2026, 12, 29, 10, 0);
        given(messageReportService.findPending("user@test.com", 1, 5)).willReturn(new PageResponse<>(
                List.of(new ReportedMessageResponse(7L, "보낸이", 3L, "나쁜 말", at, ReportReason.ABUSE, "욕설",
                        at.plusHours(1))), 1, 5, 6, 2));

        mockMvc.perform(get(ADMIN_URL).param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].messageId").value(7))
                .andExpect(jsonPath("$.content[0].sender").value("보낸이"))
                .andExpect(jsonPath("$.content[0].senderId").value(3))
                .andExpect(jsonPath("$.content[0].content").value("나쁜 말"))
                .andExpect(jsonPath("$.content[0].sentAt").value("2026-12-29T10:00:00"))
                .andExpect(jsonPath("$.content[0].reason").value("ABUSE"))
                .andExpect(jsonPath("$.content[0].detail").value("욕설"))
                .andExpect(jsonPath("$.content[0].reportedAt").value("2026-12-29T11:00:00"))
                .andExpect(jsonPath("$.totalElements").value(6));
    }

    @Test
    void 기각은_204_승인은_200과_결과다() throws Exception {
        given(reportResolveService.resolveMessage("user@test.com", 1L, new ReportResolveRequest(null, null)))
                .willReturn(new ReportResolveResponse(1, ReportResolveResponse.Suspension.NONE, null));

        mockMvc.perform(post(ADMIN_URL + "/1/dismiss")).andExpect(status().isNoContent());
        verify(messageReportService).dismiss("user@test.com", 1L);
        postJson(ADMIN_URL + "/1/resolve", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedCount").value(1))
                .andExpect(jsonPath("$.suspension").value("NONE"));
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {"FORBIDDEN", "CANNOT_SUSPEND_ADMIN", "MESSAGE_NOT_FOUND", "NO_PENDING_REPORTS"})
    void 기각과_승인의_서비스_오류는_정해진_상태_코드가_된다(ErrorCode code) throws Exception {
        willThrow(new BusinessException(code)).given(messageReportService).dismiss(anyString(), anyLong());
        given(reportResolveService.resolveMessage(anyString(), anyLong(), any())).willThrow(new BusinessException(code));

        mockMvc.perform(post(ADMIN_URL + "/1/dismiss")).andExpect(status().is(code.getStatus().value()));
        postJson(ADMIN_URL + "/1/resolve", "{}").andExpect(status().is(code.getStatus().value()));
    }

    @Test
    void 관리자가_아니면_목록이_403이다() throws Exception {
        given(messageReportService.findPending(anyString(), anyInt(), anyInt()))
                .willThrow(new BusinessException(ErrorCode.FORBIDDEN));

        mockMvc.perform(get(ADMIN_URL)).andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_모두_401이다() throws Exception {
        postJson("/api/messages/1/reports", "{\"reason\": \"SPAM\"}").andExpect(status().isUnauthorized());
        mockMvc.perform(get(ADMIN_URL)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(ADMIN_URL + "/1/dismiss")).andExpect(status().isUnauthorized());
        postJson(ADMIN_URL + "/1/resolve", "{}").andExpect(status().isUnauthorized());

        verifyNoInteractions(messageReportService, reportResolveService);
    }
}
