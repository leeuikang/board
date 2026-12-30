package org.board.member.dto;

import org.board.member.domain.Member;
import org.board.member.domain.MemberFollow;

import java.time.LocalDateTime;

/** 내 팔로우 목록(docs/60). 이미지가 없으면 profileImageUrl은 null이다. */
public record FollowedMemberResponse(Long memberId, String nickname, String profileImageUrl,
                                     LocalDateTime followedAt) {

    public static FollowedMemberResponse from(MemberFollow follow) {
        Member followed = follow.getFollowed();
        return new FollowedMemberResponse(followed.getId(), followed.getNickname(), followed.getProfileImageUrl(),
                follow.getCreatedAt());
    }
}
