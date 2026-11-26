package org.board.report.repository;

import org.board.report.domain.ReportReason;

public record CommentReportReasonCount(Long commentId, ReportReason reason, long count) {
}
