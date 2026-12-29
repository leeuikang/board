package org.board.member;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** 회원 검색의 대소문자 무시·이스케이프·순서를 실제 PostgreSQL에서 다시 돌린다. Docker가 없으면 건너뛴다. */
@Testcontainers(disabledWithoutDocker = true)
class MemberSearchPostgresTest extends MemberSearchIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");
}
