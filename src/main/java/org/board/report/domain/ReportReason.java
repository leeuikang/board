package org.board.report.domain;

public enum ReportReason {
    /** 광고·도배 */
    SPAM,
    /** 욕설·비방 */
    ABUSE,
    /** 불법 정보 */
    ILLEGAL,
    /** 기타. 설명(detail)이 필수다. */
    ETC
}
