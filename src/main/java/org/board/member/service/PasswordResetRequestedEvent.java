package org.board.member.service;

/** 재설정 토큰을 저장한 뒤 발행한다. 커밋되면 {@link PasswordResetMailSender}가 메일을 보낸다. 토큰은 원문이다. */
public record PasswordResetRequestedEvent(String email, String token) {
}
