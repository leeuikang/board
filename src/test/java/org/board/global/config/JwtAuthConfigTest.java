package org.board.global.config;

import org.board.member.service.JwtTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtAuthConfigTest {

    @Test
    void 서명_키가_없으면_시작에_실패한다() {
        assertThatThrownBy(() -> new JwtAuthConfig(""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("board.jwt.secret");
    }

    @Test
    void 서명_키가_32바이트보다_짧으면_시작에_실패한다() {
        assertThatThrownBy(() -> new JwtAuthConfig("a".repeat(31)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 서명_키가_정확히_32바이트면_통과한다() {
        assertThatCode(() -> new JwtAuthConfig("a".repeat(32))).doesNotThrowAnyException();
    }

    @Test
    void 키_길이는_글자수가_아니라_UTF8_바이트로_센다() {
        // 한글 10자 = 30바이트, 11자 = 33바이트
        assertThatThrownBy(() -> new JwtAuthConfig("가".repeat(10)))
                .isInstanceOf(IllegalStateException.class);
        assertThatCode(() -> new JwtAuthConfig("가".repeat(11))).doesNotThrowAnyException();
    }

    @Test
    void 올바른_키로_만든_인코더와_디코더는_서로_맞물린다() {
        JwtAuthConfig config = new JwtAuthConfig("a".repeat(32));
        String token = new JwtTokenService(config.jwtEncoder(), Duration.ofHours(1)).issue("a@test.com");

        assertThat(config.jwtDecoder().decode(token).getSubject()).isEqualTo("a@test.com");
    }

    @Test
    void 다른_키의_디코더는_토큰을_거부한다() {
        String token = new JwtTokenService(new JwtAuthConfig("a".repeat(32)).jwtEncoder(), Duration.ofHours(1))
                .issue("a@test.com");
        JwtDecoder otherDecoder = new JwtAuthConfig("b".repeat(32)).jwtDecoder();

        assertThatThrownBy(() -> otherDecoder.decode(token)).isInstanceOf(JwtException.class);
    }
}
