package org.board.board;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/** V13(docs/23): 게시판이 생기기 전에 있던 글은 자유 게시판으로 옮겨진다. 별도의 H2 메모리 DB에서 단계별로 마이그레이션한다. */
class BoardMigrationTest {

    @Test
    void 마이그레이션_뒤_기존_글은_자유_게시판에_있다() {
        DataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:board-migration;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Flyway.configure().dataSource(dataSource).target("12").load().migrate();
        jdbc.update("""
                insert into member (created_at, updated_at, email, password, nickname, credentials_changed_at, role, suspended)
                values (current_timestamp, current_timestamp, 'old@test.com', 'encoded', '옛 회원', current_timestamp, 'USER', false)
                """);
        jdbc.update("""
                insert into post (created_at, updated_at, title, content, member_id, view_count, like_count, comment_count)
                values (current_timestamp, current_timestamp, '옛 글', '본문', (select id from member), 0, 0, 0)
                """);

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForObject("""
                select b.code from post p join board b on b.id = p.board_id where p.title = '옛 글'
                """, String.class)).isEqualTo("FREE");
    }
}
