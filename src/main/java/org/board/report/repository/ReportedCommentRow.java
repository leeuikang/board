package org.board.report.repository;

import java.time.LocalDateTime;

/** 처리되지 않은 신고를 댓글 단위로 묶은 행. */
public record ReportedCommentRow(Long commentId, Long postId, String content, String author, long reportCount,
                                 LocalDateTime lastReportedAt) {
}
