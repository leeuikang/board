package org.board.attachment;

import org.board.BoardApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** prod에서는 첨부 저장 폴더에 기본값이 없어, 지정하지 않으면 시작에 실패한다(docs/43). */
class AttachmentProdConfigTest {

    /** 명령줄 인자로 넘긴다(MailConfigTest와 같은 이유). 저장 폴더만 빼고 prod에 필요한 값을 모두 준다. */
    private static final String[] PROD_H2_WITHOUT_ATTACHMENT_DIR = {
            "--spring.datasource.url=jdbc:h2:mem:attachment-prod",
            "--spring.datasource.username=sa",
            "--spring.datasource.password=",
            "--spring.datasource.driver-class-name=org.h2.Driver",
            "--server.port=0",
            "--spring.mail.host=localhost",
            "--spring.mail.username=test",
            "--spring.mail.password=test",
            "--board.mail.from=no-reply@test.com",
            "--board.frontend.base-url=https://app.test.com"
    };

    @Test
    void prod에서_첨부_저장_폴더가_없으면_시작에_실패한다() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(BoardApplication.class)
                .profiles("prod")
                .run(PROD_H2_WITHOUT_ATTACHMENT_DIR).close())
                .hasStackTraceContaining("BOARD_ATTACHMENT_DIR");
    }
}
