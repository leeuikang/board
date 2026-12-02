package org.board.global.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * SMTP 설정이 없을 때(로컬) 메일 대신 내용을 로그로 남긴다. 링크를 로그에서 열어 흐름을 확인할 수 있다.
 * prod는 SMTP 설정이 없으면 시작에 실패하므로 이 구현을 쓰지 않는다.
 */
public class LoggingMailer implements Mailer {

    private static final Logger log = LoggerFactory.getLogger(LoggingMailer.class);

    @Override
    public void send(String to, String subject, String text) {
        log.info("SMTP 설정이 없어 메일을 보내지 않고 로그로 남깁니다. to={} subject={}\n{}", to, subject, text);
    }
}
