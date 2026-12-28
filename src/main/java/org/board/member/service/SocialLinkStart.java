package org.board.member.service;

import java.io.Serializable;
import java.time.Instant;

/** 연결 주소를 연 회원과 시각(docs/56). 제공자에서 돌아올 때까지 세션의 인가 요청에 함께 둔다. */
public record SocialLinkStart(Long memberId, Instant startedAt) implements Serializable {
}
