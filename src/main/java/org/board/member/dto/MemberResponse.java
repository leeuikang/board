package org.board.member.dto;

import org.board.member.domain.Member;

import java.time.Instant;

/** suspended가 true인데 suspendedUntil이 null이면 영구 정지다. 정지 중이 아니면 두 값은 null이다(docs/21). */
public record MemberResponse(Long id, String email, String nickname,
                             boolean suspended, Instant suspendedUntil, String suspensionReason) {

    public static MemberResponse from(Member member) {
        boolean suspended = member.isSuspended(); // 시각을 한 번만 보고, 세 값을 그 결과에 맞춘다
        return new MemberResponse(member.getId(), member.getEmail(), member.getNickname(), suspended,
                suspended ? member.getSuspendedUntil() : null,
                suspended ? member.getSuspensionReason() : null);
    }
}
