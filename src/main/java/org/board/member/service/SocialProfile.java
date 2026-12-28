package org.board.member.service;

import org.board.member.domain.SocialProvider;

import java.io.Serializable;

/**
 * 검증된 ID 토큰에서 꺼낸 값(docs/56). email은 정규화한 값이고 제공자가 주지 않았으면 null이다.
 * emailVerified는 제공자의 인증을 믿을 수 있을 때만 true다. 닉네임을 정할 때까지 세션에 둔다.
 */
public record SocialProfile(SocialProvider provider, String subject, String email, boolean emailVerified)
        implements Serializable {

    /** 로그에 실수로 남지 않도록 식별자와 이메일은 뺀다. */
    @Override
    public String toString() {
        return "SocialProfile[provider=" + provider + "]";
    }
}
