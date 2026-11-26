package org.board.report.dto;

import org.board.report.domain.ReportReason;
import org.board.report.repository.ReportedCommentRow;

import java.time.LocalDateTime;
import java.util.Map;

/** 댓글 신고 목록의 한 줄. 처리되지 않은 신고만 센다. 신고자는 보여주지 않는다(docs/17). */
public record ReportedCommentResponse(
        Long commentId,
        Long postId,
        String content,
        String author,
        long reportCount,
        Map<ReportReason, Long> reasonCounts,
        LocalDateTime lastReportedAt
) {

    public static ReportedCommentResponse from(ReportedCommentRow row, Map<ReportReason, Long> reasonCounts) {
        return new ReportedCommentResponse(row.commentId(), row.postId(), row.content(), row.author(),
                row.reportCount(), reasonCounts, row.lastReportedAt());
    }
}
