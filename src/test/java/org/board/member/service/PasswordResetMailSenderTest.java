package org.board.member.service;

import org.board.global.mail.RecordingMailer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** 재설정 메일 본문과 발송 실패 로그(docs/28). 비동기·트랜잭션 없이 메서드를 직접 부른다. */
@ExtendWith(OutputCaptureExtension.class)
class PasswordResetMailSenderTest {

    RecordingMailer mailer = new RecordingMailer();

    @Test
    void 프런트엔드_주소가_슬래시로_끝나도_링크에_슬래시가_겹치지_않는다() {
        new PasswordResetMailSender(mailer, "https://app.test.com/", Duration.ofMinutes(30))
                .send(new PasswordResetRequestedEvent("a@test.com", "abc"));

        assertThat(mailer.sentTo("a@test.com").get(0).text())
                .contains("https://app.test.com/password-reset?token=abc")
                .doesNotContain("//password-reset");
    }

    @Test
    void 본문의_유효_시간은_분_단위로_올림한다() {
        new PasswordResetMailSender(mailer, "https://app.test.com", Duration.ofSeconds(90))
                .send(new PasswordResetRequestedEvent("a@test.com", "abc"));
        new PasswordResetMailSender(mailer, "https://app.test.com", Duration.ofSeconds(30))
                .send(new PasswordResetRequestedEvent("b@test.com", "abc"));
        new PasswordResetMailSender(mailer, "https://app.test.com", Duration.ofMinutes(30))
                .send(new PasswordResetRequestedEvent("c@test.com", "abc"));

        assertThat(mailer.sentTo("a@test.com").get(0).text()).contains("2분 동안");
        assertThat(mailer.sentTo("b@test.com").get(0).text()).contains("1분 동안");
        assertThat(mailer.sentTo("c@test.com").get(0).text()).contains("30분 동안");
    }

    @Test
    void 발송에_실패하면_원인을_로그로_남기고_메일_주소와_토큰은_가린다(CapturedOutput output) {
        PasswordResetMailSender sender = new PasswordResetMailSender((to, subject, text) -> {
            throw new MailSendException("Failed messages",
                    new IllegalStateException("535 5.7.8 Authentication failed for <victim@test.com>"));
        }, "https://app.test.com", Duration.ofMinutes(30));

        sender.send(new PasswordResetRequestedEvent("victim@test.com", "secret-token"));

        assertThat(output).contains("비밀번호 재설정 메일을 보내지 못했습니다")
                .contains("MailSendException")
                .contains("535 5.7.8 Authentication failed")
                .doesNotContain("victim@test.com")
                .doesNotContain("secret-token");
    }
}
