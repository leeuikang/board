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
 * 재설정 메일을 요청 트랜잭션이 커밋된 뒤 별도 스레드에서 보낸다(docs/28). 응답이 메일 서버 속도와 무관하고,
 * 가입 여부에 따른 응답 시간 차이도 줄어든다. 롤백되면 보내지 않는다. 실패하면 로그만 남긴다(토큰·주소는 남기지 않는다).
 */
@Component
public class PasswordResetMailSender {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetMailSender.class);
    private static final String SUBJECT = "[게시판] 비밀번호 재설정";

    private final Mailer mailer;
    private final String frontendBaseUrl;
    private final Duration tokenTtl;

    public PasswordResetMailSender(Mailer mailer, @Value("${board.frontend.base-url}") String frontendBaseUrl,
                                   @Value("${board.password-reset.token-ttl}") Duration tokenTtl) {
        this.mailer = mailer;
        this.frontendBaseUrl = frontendBaseUrl;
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
                """.formatted(tokenTtl.toMinutes(), link);
        try {
            mailer.send(event.email(), SUBJECT, text);
        } catch (RuntimeException e) {
            log.warn("비밀번호 재설정 메일을 보내지 못했습니다: {}", e.getClass().getName());
        }
    }
}
