package org.board.report.dto;

import org.board.report.domain.MessageReport;
import org.board.report.domain.ReportReason;

import java.time.LocalDateTime;

/** 쪽지 신고 목록의 한 줄(docs/57). 신고한 회원은 보여주지 않는다. senderId는 보낸 회원이 탈퇴했으면 null이다. */
public record ReportedMessageResponse(
        Long messageId,
        String sender,
        Long senderId,
        String content,
        LocalDateTime sentAt,
        ReportReason reason,
        String detail,
        LocalDateTime reportedAt
) {

    public static ReportedMessageResponse from(MessageReport report) {
        return new ReportedMessageResponse(report.getMessageId(), report.getSender().getNickname(),
                report.getSender().getIdUnlessWithdrawn(), report.getContent(), report.getSentAt(),
                report.getReason(), report.getDetail(), report.getCreatedAt());
    }
}
