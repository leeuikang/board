package org.board.audit.dto;

import org.board.audit.domain.AdminAuditAction;
import org.board.audit.domain.AdminAuditLog;
import org.board.audit.domain.AdminAuditTargetType;

import java.time.LocalDateTime;

/** 작업 기록 한 줄(docs/40). adminNickname은 지금 닉네임이고, 그 뒤 탈퇴했으면 "탈퇴한 회원"이다. */
public record AdminAuditLogResponse(
        Long id,
        Long adminId,
        String adminNickname,
        AdminAuditAction action,
        AdminAuditTargetType targetType,
        String targetId,
        String detail,
        LocalDateTime createdAt
) {

    public static AdminAuditLogResponse from(AdminAuditLog log) {
        return new AdminAuditLogResponse(log.getId(), log.getAdmin().getId(), log.getAdmin().getNickname(),
                log.getAction(), log.getTargetType(), log.getTargetId(), log.getDetail(), log.getCreatedAt());
    }
}
