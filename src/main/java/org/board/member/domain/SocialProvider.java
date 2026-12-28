package org.board.member.domain;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** 소셜 로그인 제공자(docs/56). 경로와 응답에는 소문자 {@link #id()}를 쓴다. */
public enum SocialProvider {
    GOOGLE,
    KAKAO;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<SocialProvider> find(String id) {
        return Arrays.stream(values()).filter(provider -> provider.id().equals(id)).findFirst();
    }
}
