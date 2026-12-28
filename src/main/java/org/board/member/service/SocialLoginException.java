package org.board.member.service;

/** 콜백 처리 중의 실패(docs/56). JSON 오류가 아니라 프론트엔드로 돌려보내는 오류 코드가 된다. */
public class SocialLoginException extends RuntimeException {

    private final SocialLoginError error;

    public SocialLoginException(SocialLoginError error) {
        super(error.code());
        this.error = error;
    }

    public SocialLoginError getError() {
        return error;
    }
}
