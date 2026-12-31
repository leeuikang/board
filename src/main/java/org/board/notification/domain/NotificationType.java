package org.board.notification.domain;

/** 알림 종류(docs/22). */
public enum NotificationType {
    /** 내 글에 최상위 댓글이 달림 */
    COMMENT,
    /** 내 댓글에 답글이 달림 */
    REPLY,
    /** 글이나 댓글에서 나를 부름(docs/38). 글에서 부르면 댓글이 없다 */
    MENTION,
    /** 내가 한 신고를 관리자가 처리함(승인·기각, docs/45). 결과와 글·댓글은 알리지 않는다 */
    REPORT_PROCESSED,
    /** 구독한 남의 글에 최상위 댓글이 달림(docs/61). 글마다 안 읽은 것은 하나만 둔다 */
    SUBSCRIBED_COMMENT
}
