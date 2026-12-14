package org.board.notification.dto;

import org.board.notification.domain.Notification;
import org.board.notification.domain.NotificationType;

import java.time.LocalDateTime;

/** 알림 한 줄(docs/22). actor는 행동한 회원의 닉네임, actorId는 그 id(docs/27, 탈퇴했으면 null)다. */
public record NotificationResponse(
        Long id,
        NotificationType type,
        Long postId,
        Long commentId,
        String actor,
        Long actorId,
        LocalDateTime createdAt,
        boolean read
) {

    public static NotificationResponse from(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getType(),
                notification.getPost().getId(),
                notification.getComment() == null ? null : notification.getComment().getId(), // 글 멘션(docs/38)
                notification.getActor().getNickname(),
                notification.getActor().getIdUnlessWithdrawn(),
                notification.getCreatedAt(),
                notification.isRead()
        );
    }
}
