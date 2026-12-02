package org.board.global.mail;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * 보낸 메일을 모으는 가짜 구현(docs/28). 메일은 커밋 뒤 별도 스레드에서 보내므로 {@link #awaitTo}로 기다린다.
 * 테스트 클래스에 {@code @Import(RecordingMailer.Config.class)}로 넣으면 실제 {@link Mailer} 대신 쓰인다.
 */
public class RecordingMailer implements Mailer {

    public record Sent(String to, String subject, String text) {

        private static final Pattern TOKEN = Pattern.compile("password-reset\\?token=([A-Za-z0-9_-]+)");

        /** 본문의 재설정 링크에서 토큰을 꺼낸다. */
        public String token() {
            Matcher matcher = TOKEN.matcher(text);
            assertThat(matcher.find()).as("재설정 링크 in %s", text).isTrue();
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

    public List<Sent> sentTo(String to) {
        return sent.stream().filter(s -> s.to().equals(to)).toList();
    }

    /** to에게 보낸 n번째(1부터) 메일이 올 때까지 최대 5초 기다린다. */
    public Sent awaitTo(String to, int n) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            List<Sent> mails = sentTo(to);
            if (mails.size() >= n) {
                return mails.get(n - 1);
            }
            Thread.sleep(20);
        }
        return fail("%s에게 보낸 %d번째 메일이 오지 않았습니다.", to, n);
    }

    public Sent awaitTo(String to) throws InterruptedException {
        return awaitTo(to, 1);
    }
}
