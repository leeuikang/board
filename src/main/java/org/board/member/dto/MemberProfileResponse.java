package org.board.member.dto;

import org.board.member.domain.Member;

import java.time.LocalDateTime;

/**
 * 공개 프로필(docs/53). 이메일·정지 여부·역할은 담지 않는다. blocked는 로그인한 내가 이 회원을 차단했는지이고,
 * 로그인하지 않았으면 false다. 이 회원이 나를 차단했는지는 알리지 않는다(docs/30).
 * followerCount는 팔로워 수이고 누가 팔로우하는지는 보여 주지 않는다. followed는 내가 팔로우했는지다(docs/60).
 */
public record MemberProfileResponse(Long id, String nickname, String bio, String profileImageUrl,
                                    LocalDateTime joinedAt, long postCount, long commentCount, long followerCount,
                                    boolean blocked, boolean followed) {

    public static MemberProfileResponse from(Member member, long postCount, long commentCount, long followerCount,
                                             boolean blocked, boolean followed) {
        return new MemberProfileResponse(member.getId(), member.getNickname(), member.getBio(),
                member.getProfileImageUrl(), member.getCreatedAt(), postCount, commentCount, followerCount,
                blocked, followed);
    }
}
