package org.board.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.board.member.service.SocialProfile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * 닉네임을 정할 때까지 제공자가 확인한 값을 세션에 둔다(docs/56). 가입하지 않은 사람의 이메일을 DB에 남기지 않고,
 * 브라우저에는 세션 쿠키만 있어 이메일이나 식별자를 바꿔 보낼 수 없다. JWT 모드도 이 동안만 세션을 쓴다.
 */
@Component
public class SocialSignUpSession {

    private static final String ATTRIBUTE = "SOCIAL_SIGN_UP";

    private record Pending(SocialProfile profile, Instant expiresAt) implements Serializable {
    }

    private final Duration ttl;

    public SocialSignUpSession(@Value("${board.social-login.sign-up-ttl}") Duration ttl) {
        this.ttl = ttl;
    }

    void save(HttpServletRequest request, SocialProfile profile) {
        request.getSession();
        request.changeSessionId(); // 세션 고정 공격 방지
        request.getSession().setAttribute(ATTRIBUTE, new Pending(profile, Instant.now().plus(ttl)));
    }

    /** 같은 세션의 다른 요청(가입을 두 번 누름)이 그 사이 세션을 끝냈으면(JWT 모드) 기다리는 가입이 없는 것으로 본다. */
    Optional<SocialProfile> find(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        try {
            if (session == null || !(session.getAttribute(ATTRIBUTE) instanceof Pending pending)
                    || !Instant.now().isBefore(pending.expiresAt())) {
                return Optional.empty();
            }
            return Optional.of(pending.profile());
        } catch (IllegalStateException e) {
            return Optional.empty();
        }
    }

    void clear(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            try {
                session.removeAttribute(ATTRIBUTE);
            } catch (IllegalStateException e) {
                // 이미 끝난 세션이라 지울 것이 없다
            }
        }
    }
}
