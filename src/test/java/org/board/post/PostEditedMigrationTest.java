package org.board.post;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** V31(docs/49): 수정 이력이 있는 기존 글은 마지막 이력 시각으로, 없는 글은 null로 채워진다. 별도의 H2 메모리 DB에서 단계별로 마이그레이션한다. */
class PostEditedMigrationTest {

    @Test
    void 마이그레이션_뒤_이력이_있는_글은_마지막_이력_시각이고_없는_글은_null이다() {
        DataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:post-edited-migration;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Flyway.configure().dataSource(dataSource).target("30").load().migrate();
        jdbc.update("""
                insert into member (created_at, updated_at, email, password, nickname, credentials_changed_at, role, suspended)
                values (current_timestamp, current_timestamp, 'old@test.com', 'encoded', '옛 회원', current_timestamp, 'USER', false)
                """);
        long edited = insertPost(jdbc, "고친 글");
        long untouched = insertPost(jdbc, "그대로인 글");
        LocalDateTime first = LocalDateTime.of(2026, 1, 1, 9, 0);
        LocalDateTime last = LocalDateTime.of(2026, 2, 1, 9, 0);
        insertRevision(jdbc, edited, last);
        insertRevision(jdbc, edited, first);

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForObject("select edited_at from post where id = ?", Timestamp.class, edited))
                .isEqualTo(Timestamp.valueOf(last));
        assertThat(jdbc.queryForObject("select edited_at from post where id = ?", Timestamp.class, untouched)).isNull();
    }

    private static long insertPost(JdbcTemplate jdbc, String title) {
        jdbc.update("""
                insert into post (created_at, updated_at, title, content, member_id, board_id)
                values (current_timestamp, current_timestamp, ?, '본문',
                        (select id from member where email = 'old@test.com'), (select id from board where code = 'FREE'))
                """, title);
        return jdbc.queryForObject("select id from post where title = ?", Long.class, title);
    }

    private static void insertRevision(JdbcTemplate jdbc, long postId, LocalDateTime at) {
        jdbc.update("""
                insert into post_revision (created_at, updated_at, post_id, title, content)
                values (?, ?, ?, '옛 제목', '옛 본문')
                """, Timestamp.valueOf(at), Timestamp.valueOf(at), postId);
    }
}
