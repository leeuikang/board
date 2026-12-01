package org.board.member.dto;

import org.board.member.domain.Member;

import java.time.Instant;

/**
 * 정지 회원 목록 항목(docs/26). suspendedUntil이 null이면 영구 정지다. suspendedAt·suspendedById는 정지한 시각과
 * 관리자 id이고, 26 전에 정지된 회원은 null이다.
 */
public record SuspendedMemberResponse(Long id, String email, String nickname, Instant suspendedUntil,
                                      String suspensionReason, Instant suspendedAt, Long suspendedById) {

    public static SuspendedMemberResponse from(Member member) {
        return new SuspendedMemberResponse(member.getId(), member.getEmail(), member.getNickname(),
                member.getSuspendedUntil(), member.getSuspensionReason(), member.getSuspendedAt(),
                member.getSuspendedById());
    }
}
