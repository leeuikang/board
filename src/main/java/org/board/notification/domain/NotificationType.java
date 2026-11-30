package org.board.notification.domain;

/** 알림 종류(docs/22). */
public enum NotificationType {
    /** 내 글에 최상위 댓글이 달림 */
    COMMENT,
    /** 내 댓글에 답글이 달림 */
    REPLY
}
