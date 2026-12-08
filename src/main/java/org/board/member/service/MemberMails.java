package org.board.member.service;

import org.springframework.core.NestedExceptionUtils;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.regex.Pattern;

/** 메일 링크로 하는 일(비밀번호 재설정 28, 이메일 인증 29, 이메일 변경 32)이 함께 쓰는 토큰 생성·메일 본문·실패 로그. */
final class MemberMails {

    private static final int TOKEN_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    /** SMTP 서버의 오류 응답에 받는 주소가 섞여 올 수 있다(예: 550 &lt;a@b.com&gt; User unknown). */
    private static final Pattern EMAIL = Pattern.compile("[^\\s<>\"(),;:]+@[^\\s<>\"(),;:]+");

    private MemberMails() {
    }

    /** 메일 링크에 넣는 토큰 원문(Base64 URL). */
    static String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * 본문에 적는 유효 시간. 시간 단위로 나누어떨어지면 시간으로, 아니면 분(올림)으로 적는다.
     * 시간으로 올림하면 30분을 1시간으로 적어 실제보다 길게 알리게 된다(docs/29).
     */
    static String describeTtl(Duration duration) {
        long seconds = duration.toSeconds();
        return seconds % 3600 == 0 ? (seconds / 3600) + "시간" : ((seconds + 59) / 60) + "분";
    }

    /** 예외와 가장 안쪽 원인의 종류·메시지. 인증 실패·TLS 오류·시간 초과를 로그만 보고 구별할 수 있게 한다. 메일 주소는 가린다. */
    static String describe(Exception e) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(e);
        String text = cause == e ? String.valueOf(e) : e + " / 원인: " + cause;
        return EMAIL.matcher(text).replaceAll("***");
    }
}
