package org.board.member.domain;

/** 일회용 토큰의 종류. 메일로 보내는 것(docs/28·29·32)과 소셜 계정 연결 주소(docs/56). */
public enum MemberTokenType {
    PASSWORD_RESET,
    EMAIL_VERIFICATION,
    EMAIL_CHANGE,
    SOCIAL_LINK
}
