package org.board.member.service;

import org.board.global.mail.RecordingMailer;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** 이메일 변경 메일 본문(docs/32). 비동기·트랜잭션 없이 메서드를 직접 부른다. */
class EmailChangeMailSenderTest {

    RecordingMailer mailer = new RecordingMailer();
    EmailChangeMailSender sender = new EmailChangeMailSender(mailer, "https://app.test.com/", Duration.ofHours(24));

    @Test
    void 확인_메일은_새_이메일로_가고_링크는_프런트엔드_주소의_변경_경로다() {
        sender.sendLink(new EmailChangeRequestedEvent("new@test.com", "abc"));

        RecordingMailer.Sent mail = mailer.sentTo("new@test.com").get(0);
        assertThat(mail.subject()).isEqualTo("[게시판] 이메일 변경 확인");
        assertThat(mail.text())
                .contains("https://app.test.com/email-change?token=abc")
                .doesNotContain("//email-change")
                .contains("24시간 동안");
    }

    @Test
    void 알림은_이전_이메일로_간다() {
        sender.sendNotice(new EmailChangedEvent("old@test.com"));

        RecordingMailer.Sent mail = mailer.sentTo("old@test.com").get(0);
        assertThat(mail.subject()).isEqualTo("[게시판] 이메일이 바뀌었습니다");
        assertThat(mail.text()).contains("운영자에게 문의");
    }
}
