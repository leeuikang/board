package org.board.report.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.board.report.dto.ReportCreateRequest;
import org.board.report.service.ReportService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "신고")
@RestController
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @Operation(summary = "글 신고")
    @PostMapping("/api/posts/{postId}/reports")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void report(Principal principal, @PathVariable Long postId,
                       @Valid @RequestBody ReportCreateRequest request) {
        reportService.report(principal.getName(), postId, request);
    }

    @Operation(summary = "댓글 신고")
    @PostMapping("/api/comments/{commentId}/reports")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reportComment(Principal principal, @PathVariable Long commentId,
                              @Valid @RequestBody ReportCreateRequest request) {
        reportService.reportComment(principal.getName(), commentId, request);
    }
}
