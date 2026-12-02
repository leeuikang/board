package org.board.global.mail;

/**
 * 앱이 메일을 보내는 유일한 통로(docs/28). SMTP 설정이 있으면 {@link SmtpMailer}, 없으면 {@link LoggingMailer}다({@link MailConfig}).
 * Spring의 {@code MailSender}와 이름이 겹치지 않게 따로 이름 붙였다.
 */
public interface Mailer {

    /** 일반 텍스트 메일 한 통. */
    void send(String to, String subject, String text);
}
