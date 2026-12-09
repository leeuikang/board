package org.board.report.repository;

import java.time.LocalDateTime;

/** 처리되지 않은 신고를 글 단위로 묶은 행. hiddenAt은 신고로 숨긴 시각이고 null이면 보인다(docs/33). */
public record ReportedPostRow(Long postId, String title, String author, long reportCount,
                              LocalDateTime lastReportedAt, LocalDateTime hiddenAt) {
}
