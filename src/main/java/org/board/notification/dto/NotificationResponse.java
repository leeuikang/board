package org.board.notification.dto;

import org.board.notification.domain.Notification;
import org.board.notification.domain.NotificationType;
import org.board.report.domain.ReportReason;
import org.board.report.domain.ReportTarget;

import java.time.LocalDateTime;

/**
 * 알림 한 줄(docs/22). actor는 행동한 회원의 닉네임, actorId는 그 id(docs/27, 탈퇴했으면 null)다.
 * 신고 처리 완료 알림(docs/45)은 postId·commentId·actor·actorId가 null이고 report에 내 신고 정보를 담는다.
 * 다른 알림이면 report가 null이다.
 */
public record NotificationResponse(
        Long id,
        NotificationType type,
        Long postId,
        Long commentId,
        String actor,
        Long actorId,
        LocalDateTime createdAt,
        boolean read,
        Report report
) {

    /** 신고한 회원 자신의 신고: 대상 종류, 고른 사유, 신고한 시각(docs/45). */
    public record Report(ReportTarget target, ReportReason reason, LocalDateTime reportedAt) {
    }

    public static NotificationResponse from(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getType(),
                notification.getPost() == null ? null : notification.getPost().getId(), // 신고 처리 완료(docs/45)
                notification.getComment() == null ? null : notification.getComment().getId(), // 글 멘션(docs/38)
                notification.getActor() == null ? null : notification.getActor().getNickname(),
                notification.getActor() == null ? null : notification.getActor().getIdUnlessWithdrawn(),
                notification.getCreatedAt(),
                notification.isRead(),
                notification.getReportTarget() == null ? null : new Report(notification.getReportTarget(),
                        notification.getReportReason(), notification.getReportedAt())
        );
    }
}
