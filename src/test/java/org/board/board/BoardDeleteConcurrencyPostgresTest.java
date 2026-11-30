package org.board.board;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * 게시판 삭제 경합을 실제 PostgreSQL에서 다시 돌린다. H2에는 FOR SHARE가 없어 글 작성의 공유 잠금이 FOR UPDATE로 바뀌므로,
 * 공유 잠금(FOR SHARE)·FK 확인 잠금과 삭제(FOR UPDATE)의 실제 동작은 여기서만 확인된다. Docker가 없으면 건너뛴다.
 */
@Testcontainers(disabledWithoutDocker = true)
class BoardDeleteConcurrencyPostgresTest extends BoardDeleteConcurrencyIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");
}
