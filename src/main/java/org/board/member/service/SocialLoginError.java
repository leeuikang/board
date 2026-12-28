package org.board.member.service;

import java.util.Locale;

/** 콜백이 프론트엔드 주소에 붙이는 오류 코드(docs/56). 이메일이나 제공자의 오류 내용은 붙이지 않는다. */
public enum SocialLoginError {
    /** 제공자 화면에서 취소함 */
    CANCELLED,
    /** 제공자가 이메일을 주지 않음 */
    EMAIL_MISSING,
    /** 이미 가입된 이메일. 비밀번호로 로그인한 뒤 연결한다 */
    EMAIL_REGISTERED,
    /** 정지 중에 탈퇴한 이메일 */
    SIGN_UP_SUSPENDED,
    /** 연결 주소가 잘못됐거나 만료됐거나 이미 쓰임, 또는 그 사이 비밀번호가 바뀜 */
    LINK_EXPIRED,
    /** 내 회원에 그 제공자의 다른 계정이 이미 연결됨 */
    ALREADY_LINKED,
    /** 다른 회원에게 연결된 소셜 계정 */
    ACCOUNT_IN_USE,
    /** 그 밖의 실패 */
    FAILED;

    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }
}
