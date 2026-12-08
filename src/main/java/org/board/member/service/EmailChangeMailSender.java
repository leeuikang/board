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
 * 이메일 변경 메일(docs/32): 요청하면 새 이메일로 링크를, 바뀌면 이전 이메일로 알림을 보낸다. 28·29와 같이 커밋 뒤
 * 별도 스레드에서 보내고, 롤백되면 보내지 않으며, 실패하면 원인만 로그로 남긴다(토큰은 남기지 않고 메일 주소는 가린다).
 */
@Component
public class EmailChangeMailSender {

    private static final Logger log = LoggerFactory.getLogger(EmailChangeMailSender.class);
    static final String LINK_SUBJECT = "[게시판] 이메일 변경 확인";
    static final String NOTICE_SUBJECT = "[게시판] 이메일이 바뀌었습니다";

    private final Mailer mailer;
    private final String frontendBaseUrl;
    private final Duration tokenTtl;

    public EmailChangeMailSender(Mailer mailer, @Value("${board.frontend.base-url}") String frontendBaseUrl,
                                 @Value("${board.email-change.token-ttl}") Duration tokenTtl) {
        this.mailer = mailer;
        this.frontendBaseUrl = frontendBaseUrl.replaceAll("/+$", ""); // 28과 같음: 끝의 / 를 뗀다
        this.tokenTtl = tokenTtl;
    }

    @Async
    @TransactionalEventListener
    public void sendLink(EmailChangeRequestedEvent event) {
        String link = frontendBaseUrl + "/email-change?token=" + event.token();
        String text = """
                아래 링크를 열면 게시판 계정의 이메일이 이 주소로 바뀝니다.
                링크는 %s 동안 한 번만 쓸 수 있습니다. 바뀌면 모든 기기에서 로그아웃되니 이 주소로 다시 로그인해 주세요.

                %s

                요청하지 않았다면 이 메일을 무시해 주세요. 이메일은 바뀌지 않습니다.
                """.formatted(MemberMails.describeTtl(tokenTtl), link);
        send(event.newEmail(), LINK_SUBJECT, text, "이메일 변경 확인 메일");
    }

    /** 이전 이메일로 보내는 알림. 계정을 빼앗겼을 때 원래 주인이 알 수 있게 한다. 새 이메일은 적지 않는다. */
    @Async
    @TransactionalEventListener
    public void sendNotice(EmailChangedEvent event) {
        String text = """
                게시판 계정의 로그인 이메일이 다른 주소로 바뀌었습니다. 이 주소로는 더 이상 로그인할 수 없습니다.

                직접 바꾸지 않았다면 운영자에게 문의해 주세요.
                """;
        send(event.oldEmail(), NOTICE_SUBJECT, text, "이메일 변경 알림 메일");
    }

    private void send(String to, String subject, String text, String kind) {
        try {
            mailer.send(to, subject, text);
        } catch (RuntimeException e) {
            log.warn("{}을 보내지 못했습니다: {}", kind, MemberMails.describe(e));
        }
    }
}
