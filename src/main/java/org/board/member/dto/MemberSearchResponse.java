package org.board.member.dto;

import org.board.member.domain.Member;

/** 회원 검색 결과(docs/58). 프로필처럼 정지·인증 여부는 담지 않는다. id는 멘션(docs/38)·쪽지(docs/55)에 쓴다. */
public record MemberSearchResponse(Long id, String nickname, String profileImageUrl) {

    public static MemberSearchResponse from(Member member) {
        return new MemberSearchResponse(member.getId(), member.getNickname(), member.getProfileImageUrl());
    }
}
