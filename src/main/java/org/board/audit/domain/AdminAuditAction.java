package org.board.audit.domain;

/** 작업 기록에 남기는 관리자 작업(docs/40의 "남기는 작업"). 작업마다 대상 종류가 정해져 있다. */
public enum AdminAuditAction {
    ROLE_CHANGED(AdminAuditTargetType.MEMBER),
    MEMBER_SUSPENDED(AdminAuditTargetType.MEMBER),
    MEMBER_UNSUSPENDED(AdminAuditTargetType.MEMBER),
    PROFILE_RESET(AdminAuditTargetType.MEMBER),
    POST_DELETED(AdminAuditTargetType.POST),
    COMMENT_DELETED(AdminAuditTargetType.COMMENT),
    POST_REPORTS_DISMISSED(AdminAuditTargetType.POST),
    COMMENT_REPORTS_DISMISSED(AdminAuditTargetType.COMMENT),
    POST_REPORTS_RESOLVED(AdminAuditTargetType.POST),
    COMMENT_REPORTS_RESOLVED(AdminAuditTargetType.COMMENT),
    MESSAGE_REPORTS_DISMISSED(AdminAuditTargetType.MESSAGE),
    MESSAGE_REPORTS_RESOLVED(AdminAuditTargetType.MESSAGE),
    POST_PINNED(AdminAuditTargetType.POST),
    POST_UNPINNED(AdminAuditTargetType.POST),
    BOARD_CREATED(AdminAuditTargetType.BOARD),
    BOARD_UPDATED(AdminAuditTargetType.BOARD),
    BOARD_DELETED(AdminAuditTargetType.BOARD);

    private final AdminAuditTargetType targetType;

    AdminAuditAction(AdminAuditTargetType targetType) {
        this.targetType = targetType;
    }

    public AdminAuditTargetType getTargetType() {
        return targetType;
    }
}
