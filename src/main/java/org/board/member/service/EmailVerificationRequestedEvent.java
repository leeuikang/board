package org.board.member.service;

/** 인증 토큰을 저장한 뒤 발행한다. 커밋되면 {@link EmailVerificationMailSender}가 메일을 보낸다. 토큰은 원문이다. */
public record EmailVerificationRequestedEvent(String email, String token) {
}
