package org.board.member.service;

/** 이메일을 바꾼 뒤 발행한다. 커밋되면 {@link EmailChangeMailSender}가 이전 이메일로 알림을 보낸다(docs/32). */
public record EmailChangedEvent(String oldEmail) {
}
