package org.board.report.repository;

import org.board.report.domain.ReportReason;

public record ReportReasonCount(Long postId, ReportReason reason, long count) {
}
