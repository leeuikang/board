package org.board.global.mail;

import org.board.BoardApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Arrays;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SMTP 설정이 없으면 로컬은 로그로 남기고, prod는 시작에 실패한다(docs/28). */
class MailConfigTest {

    /** 명령줄 인자로 넘긴다. builder.properties()는 기본값이라 application-prod.properties에 덮인다. */
    private static final String[] PROD_H2 = {
            "--spring.datasource.url=jdbc:h2:mem:mail-prod",
            "--spring.datasource.username=sa",
            "--spring.datasource.password=",
            "--spring.datasource.driver-class-name=org.h2.Driver",
            "--server.port=0",
            "--board.mail.from=no-reply@test.com",
            "--board.frontend.base-url=https://app.test.com",
            "--board.attachment.dir=build/test-attachments" // prod는 필수(docs/43)
    };

    @Test
    void SMTP_호스트가_없으면_로그로_남기는_구현을_쓴다() {
        assertThat(new MailConfig().mailer("", "", "", "", null)).isInstanceOf(LoggingMailer.class);
    }

    @Test
    void SMTP로_보내려면_보내는_주소가_있어야_한다() {
        assertThatThrownBy(() -> new MailConfig().mailer("smtp.test.com", " ", "user", "secret", null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("board.mail.from");
    }

    @Test
    void prod에서_SMTP_설정이_없으면_시작에_실패한다() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(BoardApplication.class)
                .profiles("prod")
                .run(PROD_H2).close())
                .hasStackTraceContaining("BOARD_MAIL_HOST");
    }

    @Test
    void prod에서_SMTP를_설정하면_SMTP로_보낸다() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(BoardApplication.class)
                .profiles("prod")
                .run(withSmtp(PROD_H2))) {
            assertThat(context.getBean(Mailer.class)).isInstanceOf(SmtpMailer.class);
            // 공개 상태 확인이 SMTP 서버에 로그인하지 않는다: 메일 장애가 앱 장애(DOWN)로 보이지 않게 한다
            assertThat(context.containsBean("mailHealthContributor")).isFalse();
        }
    }

    private static String[] withSmtp(String[] args) {
        return Stream.concat(Arrays.stream(args), Stream.of(
                "--spring.mail.host=localhost", "--spring.mail.username=test", "--spring.mail.password=test"))
                .toArray(String[]::new);
    }

    /** 자동 설정의 바인딩은 풀지 못한 ${...}를 글자 그대로 두므로, MailConfig가 @Value로 읽어 시작에 실패시킨다. */
    @Test
    void prod에서_SMTP_계정이_없으면_시작에_실패한다() {
        String[] hostOnly = Stream.concat(Arrays.stream(PROD_H2), Stream.of("--spring.mail.host=localhost"))
                .toArray(String[]::new);
        assertThatThrownBy(() -> new SpringApplicationBuilder(BoardApplication.class)
                .profiles("prod")
                .run(hostOnly).close())
                .hasStackTraceContaining("BOARD_MAIL_USERNAME");
    }
}
