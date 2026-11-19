package org.board.post;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** 글 삭제 경합(FK 확인 잠금 포함)을 실제 PostgreSQL에서 다시 돌린다. Docker가 없으면 건너뛴다. */
@Testcontainers(disabledWithoutDocker = true)
class PostDeleteConcurrencyPostgresTest extends PostDeleteConcurrencyIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");
}
