package org.board.member.service;

import org.board.global.mail.Mailer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Duration;

/**
 * 인증 메일을 요청 트랜잭션이 커밋된 뒤 별도 스레드에서 보낸다(docs/29, 28의 재설정 메일과 같은 방식).
 * 롤백되면 보내지 않고, 실패하면 원인만 로그로 남긴다(토큰은 남기지 않고 메일 주소는 가린다).
 */
@Component
public class EmailVerificationMailSender {

    private static final Logger log = LoggerFactory.getLogger(EmailVerificationMailSender.class);
    private static final String SUBJECT = "[게시판] 이메일 인증";

    private final Mailer mailer;
    private final String frontendBaseUrl;
    private final Duration tokenTtl;

    public EmailVerificationMailSender(Mailer mailer, @Value("${board.frontend.base-url}") String frontendBaseUrl,
                                       @Value("${board.email-verification.token-ttl}") Duration tokenTtl) {
        this.mailer = mailer;
        this.frontendBaseUrl = frontendBaseUrl.replaceAll("/+$", ""); // 28과 같음: 끝의 / 를 뗀다
        this.tokenTtl = tokenTtl;
    }

    @Async
    @TransactionalEventListener
    public void send(EmailVerificationRequestedEvent event) {
        String link = frontendBaseUrl + "/email-verification?token=" + event.token();
        String text = """
                아래 링크를 열어 이메일 인증을 마쳐 주세요. 인증해야 글과 댓글을 쓸 수 있습니다.
                링크는 %s 동안 한 번만 쓸 수 있습니다.

                %s

                가입하지 않았다면 이 메일을 무시해 주세요.
                """.formatted(describeTtl(tokenTtl), link);
        try {
            mailer.send(event.email(), SUBJECT, text);
        } catch (RuntimeException e) {
            log.warn("이메일 인증 메일을 보내지 못했습니다: {}", PasswordResetMailSender.describe(e));
        }
    }

    /**
     * 본문에 적는 유효 시간. 시간 단위로 나누어떨어지면 시간으로, 아니면 분(28과 같이 올림)으로 적는다.
     * 시간으로 올림하면 30분을 1시간으로 적어 실제보다 길게 알리게 된다.
     */
    private static String describeTtl(Duration duration) {
        long seconds = duration.toSeconds();
        return seconds % 3600 == 0 ? (seconds / 3600) + "시간" : ((seconds + 59) / 60) + "분";
    }
}
