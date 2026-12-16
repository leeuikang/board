package org.board.report.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.global.config.ApiErrors;
import org.board.global.dto.PageResponse;
import org.board.global.exception.ErrorCode;
import org.board.report.dto.ReportResolveRequest;
import org.board.report.dto.ReportResolveResponse;
import org.board.report.dto.ReportedCommentResponse;
import org.board.report.dto.ReportedPostResponse;
import org.board.report.service.ReportResolveService;
import org.board.report.service.ReportService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 관리자 전용. 관리자인지는 서비스에서 DB의 현재 역할로 확인한다(docs/13). */
@Tag(name = "관리자")
@RestController
@RequestMapping("/api/admin/reports")
public class AdminReportController {

    private final ReportService reportService;
    private final ReportResolveService reportResolveService;

    public AdminReportController(ReportService reportService, ReportResolveService reportResolveService) {
        this.reportService = reportService;
        this.reportResolveService = reportResolveService;
    }

    @Operation(summary = "글 신고 목록 (관리자)")
    @ApiErrors({ErrorCode.FORBIDDEN})
    @GetMapping
    public PageResponse<ReportedPostResponse> findPending(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return reportService.findPending(principal.getName(), page, size);
    }

    @Operation(summary = "댓글 신고 목록 (관리자)")
    @ApiErrors({ErrorCode.FORBIDDEN})
    @GetMapping("/comments")
    public PageResponse<ReportedCommentResponse> findPendingComments(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return reportService.findPendingComments(principal.getName(), page, size);
    }

    @Operation(summary = "댓글 신고 기각 (관리자)")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.COMMENT_NOT_FOUND})
    @PostMapping("/comments/{commentId}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismissComment(Principal principal, @PathVariable Long commentId) {
        reportService.dismissComment(principal.getName(), commentId);
    }

    @Operation(summary = "글 신고 기각 (관리자)")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.POST_NOT_FOUND})
    @PostMapping("/posts/{postId}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(Principal principal, @PathVariable Long postId) {
        reportService.dismiss(principal.getName(), postId);
    }

    @Operation(summary = "글 신고 승인 (관리자)")
    @ApiErrors({ErrorCode.SUSPEND_REASON_REQUIRED, ErrorCode.SUSPEND_DAYS_REQUIRED, ErrorCode.FORBIDDEN,
            ErrorCode.CANNOT_SUSPEND_ADMIN, ErrorCode.POST_NOT_FOUND, ErrorCode.NO_PENDING_REPORTS})
    @PostMapping("/posts/{postId}/resolve")
    public ReportResolveResponse resolve(Principal principal, @PathVariable Long postId,
                                         @RequestBody @Valid ReportResolveRequest request) {
        return reportResolveService.resolve(principal.getName(), postId, request);
    }

    @Operation(summary = "댓글 신고 승인 (관리자)")
    @ApiErrors({ErrorCode.SUSPEND_REASON_REQUIRED, ErrorCode.SUSPEND_DAYS_REQUIRED, ErrorCode.FORBIDDEN,
            ErrorCode.CANNOT_SUSPEND_ADMIN, ErrorCode.COMMENT_NOT_FOUND, ErrorCode.NO_PENDING_REPORTS})
    @PostMapping("/comments/{commentId}/resolve")
    public ReportResolveResponse resolveComment(Principal principal, @PathVariable Long commentId,
                                                @RequestBody @Valid ReportResolveRequest request) {
        return reportResolveService.resolveComment(principal.getName(), commentId, request);
    }
}
