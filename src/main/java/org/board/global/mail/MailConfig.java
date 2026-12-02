package org.board.global.mail;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * {@code spring.mail.host}가 있으면 SMTP로, 없으면 로그로 보낸다(docs/28).
 * prod는 SMTP 값이 {@code ${BOARD_MAIL_*}}라 환경변수가 없으면 여기서 값을 읽는 순간 시작에 실패한다(DB 접속 정보와 같음).
 */
@Configuration
public class MailConfig {

    /**
     * username·password는 쓰지 않지만 일부러 받는다. 자동 설정은 값을 바인딩으로 읽는데, 바인딩은 풀 수 없는
     * {@code ${...}}를 글자 그대로 두어 prod가 시작된 뒤에야 메일 인증이 실패한다. {@code @Value}는 시작 시점에 실패한다.
     */
    @Bean
    Mailer mailer(@Value("${spring.mail.host:}") String host, @Value("${board.mail.from:}") String from,
                  @Value("${spring.mail.username:}") String username, @Value("${spring.mail.password:}") String password,
                  ObjectProvider<JavaMailSender> javaMailSender) {
        if (host.isBlank()) {
            return new LoggingMailer();
        }
        if (from.isBlank()) {
            throw new IllegalStateException("SMTP로 보내려면 board.mail.from(보내는 주소)을 설정해야 합니다.");
        }
        return new SmtpMailer(javaMailSender.getObject(), from);
    }
}
