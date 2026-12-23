package org.board.attachment;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** 첨부의 잠금(붙이기·지우기·정리의 경합, docs/42·52)을 실제 PostgreSQL에서 다시 돌린다. Docker가 없으면 건너뛴다. */
@Testcontainers(disabledWithoutDocker = true)
class AttachmentPostgresTest extends AttachmentIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");
}
