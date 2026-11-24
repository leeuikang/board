package org.board.member.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityEventLoggerTest {

    @Test
    void 이메일은_첫_글자와_도메인만_남긴다() {
        assertThat(SecurityEventLogger.maskEmail("nobody@log.com")).isEqualTo("n***@log.com");
    }

    @Test
    void 이메일_형식이_아니면_모두_가린다() {
        assertThat(SecurityEventLogger.maskEmail("not-an-email")).isEqualTo("***");
        assertThat(SecurityEventLogger.maskEmail("@log.com")).isEqualTo("***");
    }

    @Test
    void 줄바꿈_같은_문자로_로그_줄을_꾸며_넣을_수_없다() {
        assertThat(SecurityEventLogger.maskEmail("\na@log.com\nevent=LOGIN_SUCCESS"))
                .isEqualTo("****@log.com?event?LOGIN?SUCCESS")
                .doesNotContain("\n");
    }
}
