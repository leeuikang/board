package org.board.member.dto;

import org.board.member.domain.MemberBlock;

import java.time.LocalDateTime;

/** 내 차단 목록(docs/30). 차단과 탈퇴가 겹쳐 남은 행이면 memberId는 null, 닉네임은 "탈퇴한 회원"이다. */
public record BlockedMemberResponse(Long memberId, String nickname, LocalDateTime blockedAt) {

    public static BlockedMemberResponse from(MemberBlock block) {
        return new BlockedMemberResponse(block.getBlocked().getIdUnlessWithdrawn(), block.getBlocked().getNickname(),
                block.getCreatedAt());
    }
}
