package org.board.report.repository;

import java.time.LocalDateTime;

/** 처리되지 않은 신고를 글 단위로 묶은 행. */
public record ReportedPostRow(Long postId, String title, String author, long reportCount,
                              LocalDateTime lastReportedAt) {
}
