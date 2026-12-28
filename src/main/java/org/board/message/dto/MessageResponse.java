package org.board.message.dto;

import org.board.member.domain.Member;
import org.board.message.domain.Message;

import java.time.LocalDateTime;

/**
 * 쪽지(docs/55). partner는 상대 회원의 지금 닉네임이고 partnerId는 그 id(탈퇴했으면 null)다.
 * 보낸 쪽지의 read는 상대가 읽었는지다.
 */
public record MessageResponse(
        Long id,
        String partner,
        Long partnerId,
        String content,
        LocalDateTime createdAt,
        boolean read
) {

    public static MessageResponse received(Message message) {
        return of(message, message.getSender());
    }

    public static MessageResponse sent(Message message) {
        return of(message, message.getRecipient());
    }

    private static MessageResponse of(Message message, Member partner) {
        return new MessageResponse(message.getId(), partner.getNickname(), partner.getIdUnlessWithdrawn(),
                message.getContent(), message.getCreatedAt(), message.isRead());
    }
}
