package org.board.member.dto;

import org.board.member.domain.SocialAccount;

import java.time.LocalDateTime;

/** 내가 연결한 소셜 계정(docs/56). 제공자의 이메일·식별자는 담지 않는다. */
public record SocialAccountResponse(String provider, LocalDateTime linkedAt) {

    public static SocialAccountResponse from(SocialAccount account) {
        return new SocialAccountResponse(account.getProvider().id(), account.getCreatedAt());
    }
}
