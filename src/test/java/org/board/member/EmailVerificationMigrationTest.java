package org.board.member;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/** V18(docs/29): 이메일 인증이 생기기 전에 가입한 회원은 인증된 것으로 채워진다. 별도의 H2 메모리 DB에서 단계별로 마이그레이션한다. */
class EmailVerificationMigrationTest {

    @Test
    void 마이그레이션_뒤_기존_회원은_인증된_상태다() {
        DataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:email-verification-migration;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Flyway.configure().dataSource(dataSource).target("17").load().migrate();
        jdbc.update("""
                insert into member (created_at, updated_at, email, password, nickname, credentials_changed_at, role, suspended)
                values (current_timestamp, current_timestamp, 'old@test.com', 'encoded', '옛 회원', current_timestamp, 'USER', false)
                """);

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForObject("select count(*) from member where email = 'old@test.com' and email_verified_at is not null",
                Integer.class)).isEqualTo(1);
    }
}
