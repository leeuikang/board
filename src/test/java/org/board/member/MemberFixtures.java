package org.board.member;

import org.board.member.domain.Member;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 이메일 인증(docs/29) 뒤에 글·댓글을 쓰는 테스트용. 미인증 회원의 403은 EmailVerificationIntegrationTest에서 확인한다.
 */
public final class MemberFixtures {

    private MemberFixtures() {
    }

    /** 저장하기 전의 회원을 인증된 상태로 만든다. */
    public static Member verified(Member member) {
        member.verifyEmail(Instant.now());
        return member;
    }

    /** API로 가입한 회원을 인증된 상태로 만든다. 메일 링크를 거치는 흐름은 EmailVerificationIntegrationTest가 본다. */
    public static void verifyEmail(JdbcTemplate jdbcTemplate, String email) {
        int updated = jdbcTemplate.update("update member set email_verified_at = current_timestamp where email = ?",
                Member.normalizeEmail(email));
        assertThat(updated).as("가입된 회원 %s", email).isEqualTo(1);
    }
}
