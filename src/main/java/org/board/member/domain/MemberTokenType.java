package org.board.member.domain;

/** 메일로 보내는 일회용 토큰의 종류(docs/28·29·32). */
public enum MemberTokenType {
    PASSWORD_RESET,
    EMAIL_VERIFICATION,
    EMAIL_CHANGE
}
