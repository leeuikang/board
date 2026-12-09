package org.board.report.dto;

import org.board.report.domain.ReportReason;
import org.board.report.repository.ReportedPostRow;

import java.time.LocalDateTime;
import java.util.Map;

/** 신고 목록의 한 줄. 처리되지 않은 신고만 센다. 신고자는 보여주지 않는다(docs/13). hidden은 신고로 숨겨졌는지(docs/33). */
public record ReportedPostResponse(
        Long postId,
        String title,
        String author,
        long reportCount,
        Map<ReportReason, Long> reasonCounts,
        LocalDateTime lastReportedAt,
        boolean hidden
) {

    public static ReportedPostResponse from(ReportedPostRow row, Map<ReportReason, Long> reasonCounts) {
        return new ReportedPostResponse(row.postId(), row.title(), row.author(), row.reportCount(), reasonCounts,
                row.lastReportedAt(), row.hiddenAt() != null);
    }
}
