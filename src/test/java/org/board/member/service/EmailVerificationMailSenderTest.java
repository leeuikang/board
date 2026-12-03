package org.board.member.service;

import org.board.global.mail.RecordingMailer;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** 인증 메일 본문(docs/29). 비동기·트랜잭션 없이 메서드를 직접 부른다. */
class EmailVerificationMailSenderTest {

    RecordingMailer mailer = new RecordingMailer();

    private String textFor(Duration ttl) {
        new EmailVerificationMailSender(mailer, "https://app.test.com/", ttl)
                .send(new EmailVerificationRequestedEvent("a@test.com", "abc"));
        return mailer.sentTo("a@test.com").get(mailer.sentTo("a@test.com").size() - 1).text();
    }

    @Test
    void 링크는_프런트엔드_주소의_인증_경로이고_슬래시가_겹치지_않는다() {
        assertThat(textFor(Duration.ofHours(24)))
                .contains("https://app.test.com/email-verification?token=abc")
                .doesNotContain("//email-verification");
    }

    @Test
    void 유효_시간은_시간으로_나누어떨어지면_시간으로_아니면_분으로_올림해_적어_실제보다_길게_알리지_않는다() {
        assertThat(textFor(Duration.ofHours(24))).contains("24시간 동안");
        assertThat(textFor(Duration.ofMinutes(30))).contains("30분 동안");
        assertThat(textFor(Duration.ofMinutes(90))).contains("90분 동안");
        assertThat(textFor(Duration.ofSeconds(90))).contains("2분 동안");
    }
}
