package org.board.report.repository;

import org.board.report.domain.MessageReport;
import org.board.report.domain.ReportReason;

import java.time.LocalDateTime;

/** 처리되지 않은 신고 하나: 신고한 회원, 고른 사유, 신고한 시각. 신고 처리 완료 알림(docs/45)에 쓴다. */
public record PendingReport(Long memberId, ReportReason reason, LocalDateTime reportedAt) {

    public static PendingReport from(MessageReport report) {
        return new PendingReport(report.getMember().getId(), report.getReason(), report.getCreatedAt());
    }
}
