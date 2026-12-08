package org.board.member.service;

/** 변경 토큰을 저장한 뒤 발행한다. 커밋되면 {@link EmailChangeMailSender}가 새 이메일로 링크를 보낸다. 토큰은 원문이다. */
public record EmailChangeRequestedEvent(String newEmail, String token) {
}
