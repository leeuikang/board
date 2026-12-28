package org.board.member.dto;

import org.board.member.domain.Member;

import java.time.Instant;

/**
 * suspended가 true인데 suspendedUntil이 null이면 영구 정지다. 정지 중이 아니면 두 값은 null이다(docs/21).
 * bio·profileImageUrl은 없으면 null이다(docs/53).
 * emailVerified가 false면 글·댓글 작성과 신고를 할 수 없다(docs/29).
 * passwordSet이 false면 소셜로 가입해 비밀번호가 없다. 비밀번호가 필요한 요청 전에 재설정 메일로 정해야 한다(docs/56).
 */
public record MemberResponse(Long id, String email, String nickname, String bio, String profileImageUrl,
                             boolean emailVerified, boolean passwordSet,
                             boolean suspended, Instant suspendedUntil, String suspensionReason) {

    public static MemberResponse from(Member member) {
        boolean suspended = member.isSuspended(); // 시각을 한 번만 보고, 세 값을 그 결과에 맞춘다
        return new MemberResponse(member.getId(), member.getEmail(), member.getNickname(), member.getBio(),
                member.getProfileImageUrl(), member.isEmailVerified(), member.isPasswordSet(),
                suspended, suspended ? member.getSuspendedUntil() : null,
                suspended ? member.getSuspensionReason() : null);
    }
}
