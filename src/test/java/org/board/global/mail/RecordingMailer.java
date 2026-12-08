package org.board.global.mail;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * 보낸 메일을 모으는 가짜 구현(docs/28). 메일은 커밋 뒤 별도 스레드에서 보내므로 {@link #awaitResetTo}·
 * {@link #awaitVerificationTo}로 기다린다. 가입하면 인증 메일(docs/29)이 먼저 가므로 링크 종류로 골라 센다. 이메일 변경(docs/32)의 링크·알림도 따로 기다린다.
 * 테스트 클래스에 {@code @Import(RecordingMailer.Config.class)}로 넣으면 실제 {@link Mailer} 대신 쓰인다.
 */
public class RecordingMailer implements Mailer {

    private static final String RESET_LINK = "/password-reset?token=";
    private static final String VERIFICATION_LINK = "/email-verification?token=";
    private static final String EMAIL_CHANGE_LINK = "/email-change?token=";
    private static final String EMAIL_CHANGED_SUBJECT = "[게시판] 이메일이 바뀌었습니다";

    public record Sent(String to, String subject, String text) {

        private static final Pattern TOKEN = Pattern.compile("(?:password-reset|email-verification|email-change)\\?token=([A-Za-z0-9_-]+)");

        /** 본문의 재설정·인증·이메일 변경 링크에서 토큰을 꺼낸다. */
        public String token() {
            Matcher matcher = TOKEN.matcher(text);
            assertThat(matcher.find()).as("메일 링크 in %s", text).isTrue();
            return matcher.group(1);
        }
    }

    @TestConfiguration
    public static class Config {

        @Bean
        @Primary
        RecordingMailer recordingMailer() {
            return new RecordingMailer();
        }
    }

    private final List<Sent> sent = new CopyOnWriteArrayList<>();

    @Override
    public void send(String to, String subject, String text) {
        sent.add(new Sent(to, subject, text));
    }

    /** to에게 보낸 모든 메일(재설정·인증). */
    public List<Sent> sentTo(String to) {
        return sent.stream().filter(s -> s.to().equals(to)).toList();
    }

    /** to에게 보낸 n번째(1부터) 재설정 메일이 올 때까지 최대 5초 기다린다. */
    public Sent awaitResetTo(String to, int n) throws InterruptedException {
        return await(to, RESET_LINK, n);
    }

    public Sent awaitResetTo(String to) throws InterruptedException {
        return awaitResetTo(to, 1);
    }

    /** to에게 보낸 n번째(1부터) 인증 메일이 올 때까지 최대 5초 기다린다. */
    public Sent awaitVerificationTo(String to, int n) throws InterruptedException {
        return await(to, VERIFICATION_LINK, n);
    }

    public Sent awaitVerificationTo(String to) throws InterruptedException {
        return awaitVerificationTo(to, 1);
    }

    /** to(새 이메일)에게 보낸 n번째(1부터) 이메일 변경 확인 메일이 올 때까지 최대 5초 기다린다(docs/32). */
    public Sent awaitEmailChangeTo(String to, int n) throws InterruptedException {
        return await(to, s -> s.text().contains(EMAIL_CHANGE_LINK), EMAIL_CHANGE_LINK, n);
    }

    public Sent awaitEmailChangeTo(String to) throws InterruptedException {
        return awaitEmailChangeTo(to, 1);
    }

    /** to(이전 이메일)에게 보낸 "이메일이 바뀌었습니다" 알림이 올 때까지 최대 5초 기다린다(docs/32). */
    public Sent awaitEmailChangedNoticeTo(String to) throws InterruptedException {
        return await(to, s -> s.subject().equals(EMAIL_CHANGED_SUBJECT), EMAIL_CHANGED_SUBJECT, 1);
    }

    /** 지금까지 to에게 보낸 이메일 변경 확인 메일 수. */
    public long emailChangesSentTo(String to) {
        return sentTo(to).stream().filter(s -> s.text().contains(EMAIL_CHANGE_LINK)).count();
    }

    /** 지금까지 to에게 보낸 인증 메일 수. */
    public long verificationsSentTo(String to) {
        return sentTo(to).stream().filter(s -> s.text().contains(VERIFICATION_LINK)).count();
    }

    private Sent await(String to, String link, int n) throws InterruptedException {
        return await(to, s -> s.text().contains(link), link, n);
    }

    private Sent await(String to, Predicate<Sent> kind, String description, int n) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            List<Sent> mails = sentTo(to).stream().filter(kind).toList();
            if (mails.size() >= n) {
                return mails.get(n - 1);
            }
            Thread.sleep(20);
        }
        return fail("%s에게 보낸 %d번째 메일(%s)이 오지 않았습니다.", to, n, description);
    }
}
