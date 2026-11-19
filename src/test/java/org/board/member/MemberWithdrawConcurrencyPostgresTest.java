package org.board.member;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** 탈퇴 경합(회원 → 글 잠금 순서)을 실제 PostgreSQL에서 다시 돌린다. Docker가 없으면 건너뛴다. */
@Testcontainers(disabledWithoutDocker = true)
class MemberWithdrawConcurrencyPostgresTest extends MemberWithdrawConcurrencyIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");
}
