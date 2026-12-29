package org.board.report.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.global.config.ApiErrors;
import org.board.global.dto.PageResponse;
import org.board.global.exception.ErrorCode;
import org.board.report.dto.ReportCreateRequest;
import org.board.report.dto.ReportResolveRequest;
import org.board.report.dto.ReportResolveResponse;
import org.board.report.dto.ReportedMessageResponse;
import org.board.report.service.MessageReportService;
import org.board.report.service.ReportResolveService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 쪽지 신고(docs/57). 관리자인지는 서비스에서 DB의 현재 역할로 확인한다(docs/13). */
@RestController
public class MessageReportController {

    private final MessageReportService messageReportService;
    private final ReportResolveService reportResolveService;

    public MessageReportController(MessageReportService messageReportService,
                                   ReportResolveService reportResolveService) {
        this.messageReportService = messageReportService;
        this.reportResolveService = reportResolveService;
    }

    @Tag(name = "신고")
    @Operation(summary = "쪽지 신고 (받은 쪽지만)")
    @ApiErrors({ErrorCode.REPORT_DETAIL_REQUIRED, ErrorCode.MESSAGE_NOT_FOUND, ErrorCode.ALREADY_REPORTED_MESSAGE})
    @PostMapping("/api/messages/{messageId}/reports")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void report(Principal principal, @PathVariable Long messageId,
                       @Valid @RequestBody ReportCreateRequest request) {
        messageReportService.report(principal.getName(), messageId, request);
    }

    @Tag(name = "관리자")
    @Operation(summary = "쪽지 신고 목록 (관리자)")
    @ApiErrors({ErrorCode.FORBIDDEN})
    @GetMapping("/api/admin/reports/messages")
    public PageResponse<ReportedMessageResponse> findPending(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return messageReportService.findPending(principal.getName(), page, size);
    }

    @Tag(name = "관리자")
    @Operation(summary = "쪽지 신고 기각 (관리자)")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.MESSAGE_NOT_FOUND, ErrorCode.NO_PENDING_REPORTS})
    @PostMapping("/api/admin/reports/messages/{messageId}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(Principal principal, @PathVariable Long messageId) {
        messageReportService.dismiss(principal.getName(), messageId);
    }

    @Tag(name = "관리자")
    @Operation(summary = "쪽지 신고 승인 (관리자)", description = "쪽지는 지우지 않는다.")
    @ApiErrors({ErrorCode.SUSPEND_REASON_REQUIRED, ErrorCode.SUSPEND_DAYS_REQUIRED, ErrorCode.FORBIDDEN,
            ErrorCode.CANNOT_SUSPEND_ADMIN, ErrorCode.MESSAGE_NOT_FOUND, ErrorCode.NO_PENDING_REPORTS})
    @PostMapping("/api/admin/reports/messages/{messageId}/resolve")
    public ReportResolveResponse resolve(Principal principal, @PathVariable Long messageId,
                                         @RequestBody @Valid ReportResolveRequest request) {
        return reportResolveService.resolveMessage(principal.getName(), messageId, request);
    }
}
