package org.board.member.service;

import org.board.global.mail.Mailer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Duration;
import java.util.regex.Pattern;

/**
 * 재설정 메일을 요청 트랜잭션이 커밋된 뒤 별도 스레드에서 보낸다(docs/28). 응답이 메일 서버 속도와 무관하고,
 * 가입 여부에 따른 응답 시간 차이도 줄어든다. 롤백되면 보내지 않는다. 실패하면 원인만 로그로 남긴다(토큰은 남기지 않고,
 * SMTP 서버 응답에 섞인 메일 주소는 가린다).
 */
@Component
public class PasswordResetMailSender {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetMailSender.class);
    private static final String SUBJECT = "[게시판] 비밀번호 재설정";
    /** SMTP 서버의 오류 응답에 받는 주소가 섞여 올 수 있다(예: 550 &lt;a@b.com&gt; User unknown). */
    private static final Pattern EMAIL = Pattern.compile("[^\\s<>\"(),;:]+@[^\\s<>\"(),;:]+");

    private final Mailer mailer;
    private final String frontendBaseUrl;
    private final Duration tokenTtl;

    public PasswordResetMailSender(Mailer mailer, @Value("${board.frontend.base-url}") String frontendBaseUrl,
                                   @Value("${board.password-reset.token-ttl}") Duration tokenTtl) {
        this.mailer = mailer;
        // 끝에 / 를 붙여 설정해도 링크가 //password-reset 이 되지 않게 한다
        this.frontendBaseUrl = frontendBaseUrl.replaceAll("/+$", "");
        this.tokenTtl = tokenTtl;
    }

    @Async
    @TransactionalEventListener
    public void send(PasswordResetRequestedEvent event) {
        // 토큰은 Base64 URL 형식이라 쿼리 문자열에 그대로 넣을 수 있다
        String link = frontendBaseUrl + "/password-reset?token=" + event.token();
        String text = """
                아래 링크에서 비밀번호를 다시 정해 주세요. 링크는 %d분 동안 한 번만 쓸 수 있습니다.

                %s

                요청하지 않았다면 이 메일을 무시해 주세요. 비밀번호는 바뀌지 않습니다.
                """.formatted(minutesRoundedUp(tokenTtl), link);
        try {
            mailer.send(event.email(), SUBJECT, text);
        } catch (RuntimeException e) {
            log.warn("비밀번호 재설정 메일을 보내지 못했습니다: {}", describe(e));
        }
    }

    /** 본문에 적는 분. 내림하면 실제보다 짧게(30초면 0분) 적히므로 올림한다. */
    private static long minutesRoundedUp(Duration duration) {
        return (duration.toSeconds() + 59) / 60;
    }

    /** 예외와 가장 안쪽 원인의 종류·메시지. 인증 실패·TLS 오류·시간 초과를 로그만 보고 구별할 수 있게 한다. 인증 메일(docs/29)도 쓴다. */
    static String describe(Exception e) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(e);
        String text = cause == e ? String.valueOf(e) : e + " / 원인: " + cause;
        return EMAIL.matcher(text).replaceAll("***");
    }
}
