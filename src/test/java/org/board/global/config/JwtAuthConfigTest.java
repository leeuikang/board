package org.board.global.config;

import org.junit.jupiter.api.Test;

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
}
