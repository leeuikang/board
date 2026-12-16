package org.board.audit.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.audit.domain.AdminAuditAction;
import org.board.audit.dto.AdminAuditLogResponse;
import org.board.audit.service.AdminAuditLogService;
import org.board.global.config.ApiErrors;
import org.board.global.dto.PageResponse;
import org.board.global.exception.ErrorCode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 관리자 작업 기록(docs/40). */
@Tag(name = "관리자")
@RestController
public class AdminAuditLogController {

    private final AdminAuditLogService adminAuditLogService;

    public AdminAuditLogController(AdminAuditLogService adminAuditLogService) {
        this.adminAuditLogService = adminAuditLogService;
    }

    @Operation(summary = "작업 기록 (최신순)")
    @ApiErrors({ErrorCode.FORBIDDEN})
    @GetMapping("/api/admin/audit-logs")
    public PageResponse<AdminAuditLogResponse> findAll(
            Principal principal,
            @RequestParam(required = false) Long adminId,
            @RequestParam(required = false) AdminAuditAction action,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return adminAuditLogService.findAll(principal.getName(), adminId, action, page, size);
    }
}
