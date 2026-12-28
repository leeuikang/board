package org.board.member.controller;

import org.board.member.service.SocialLoginError;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 소셜 로그인이 끝난 뒤 보내는 프론트엔드의 고정된 화면(docs/56). 요청이 보낸 주소로는 보내지 않는다. */
@Component
public class SocialLoginRedirects {

    private final String page;

    public SocialLoginRedirects(@Value("${board.frontend.base-url}") String frontendBaseUrl) {
        this.page = frontendBaseUrl + "/social-login";
    }

    String loggedIn() {
        return page + "?result=login";
    }

    /** 닉네임을 받아 가입을 마쳐야 한다. */
    String signUp() {
        return page + "?result=sign_up";
    }

    String linked() {
        return page + "?result=linked";
    }

    String error(SocialLoginError error) {
        return page + "?error=" + error.code();
    }
}
