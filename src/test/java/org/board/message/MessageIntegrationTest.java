package org.board.message;

import jakarta.persistence.EntityManagerFactory;
import org.board.member.MemberFixtures;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 쪽지(docs/55). 보내기 한도(1분에 5개)는 실제 값으로 돌린다. 한도보다 많이 보내는 테스트는 DB에 바로 넣거나 회원을 새로 만든다. */
@SpringBootTest(properties = {"board.write-limit.message=5", "board.write-limit.window=1m"})
@AutoConfigureMockMvc
class MessageIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    /** 가입·인증·로그인한 회원. */
    private record User(long id, String email, MockHttpSession session) {
    }

    private User user(String email) throws Exception {
        mockMvc.perform(post("/api/members").contentType(MediaType.APPLICATION_JSON).content("""
                {"email": "%s", "password": "password1", "nickname": "%s"}
                """.formatted(email, email.substring(0, email.indexOf('@'))))).andExpect(status().isCreated());
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        MockHttpSession session = (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        Long id = jdbcTemplate.queryForObject("select id from member where email = ?", Long.class, email);
        return new User(id, email, session);
    }

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.session(user.session()));
    }

    private ResultActions send(User from, long recipientId, String content) throws Exception {
        return as(from, post("/api/messages").contentType(MediaType.APPLICATION_JSON).content("""
                {"recipientId": %d, "content": "%s"}
                """.formatted(recipientId, content)));
    }

    private long sendOk(User from, User to, String content) throws Exception {
        String body = send(from, to.id(), content).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll("(?s)^\\{\"id\":([0-9]+).*", "$1"));
    }

    /** 한도와 무관하게 행을 바로 넣는다. */
    private long insert(User from, User to) {
        jdbcTemplate.update("insert into message (created_at, updated_at, sender_id, recipient_id, content) "
                + "values (current_timestamp, current_timestamp, ?, ?, '쪽지')", from.id(), to.id());
        return jdbcTemplate.queryForObject("select max(id) from message where sender_id = ? and recipient_id = ?",
                Long.class, from.id(), to.id());
    }

    private ResultActions received(User user) throws Exception {
        return as(user, get("/api/members/me/messages/received")).andExpect(status().isOk());
    }

    private ResultActions sent(User user) throws Exception {
        return as(user, get("/api/members/me/messages/sent")).andExpect(status().isOk());
    }

    private void expectUnread(User user, int count) throws Exception {
        as(user, get("/api/members/me/messages/unread-count"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(count));
    }

    private ResultActions read(User user, long id) throws Exception {
        return as(user, post("/api/messages/" + id + "/read"));
    }

    private ResultActions remove(User user, long id) throws Exception {
        return as(user, delete("/api/messages/" + id));
    }

    private void block(User blocker, User target) throws Exception {
        as(blocker, post("/api/members/" + target.id() + "/block")).andExpect(status().isNoContent());
    }

    private ResultActions withdraw(User user) throws Exception {
        return as(user, delete("/api/members/me").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\": \"password1\"}"));
    }

    private long rows(long messageId) {
        return jdbcTemplate.queryForObject("select count(*) from message where id = ?", Long.class, messageId);
    }

    private long rowsBetween(User a, User b) {
        return jdbcTemplate.queryForObject("select count(*) from message where sender_id in (?, ?) "
                + "and recipient_id in (?, ?)", Long.class, a.id(), b.id(), a.id(), b.id());
    }

    private static int statusOf(ResultActions result) {
        return result.andReturn().getResponse().getStatus();
    }

    private static List<Integer> runTogether(List<Callable<Integer>> tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> task : tasks) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(20, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 보내면_보낸_쪽지함과_상대의_받은_쪽지함에_최신순으로_나온다() throws Exception {
        User a = user("a@msg-send.com");
        User b = user("b@msg-send.com");
        send(a, b.id(), "첫째").andExpect(status().isCreated())
                .andExpect(jsonPath("$.partner").value("b"))
                .andExpect(jsonPath("$.partnerId").value(b.id()))
                .andExpect(jsonPath("$.content").value("첫째"))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.read").value(false));
        sendOk(a, b, "둘째");

        sent(a).andExpect(jsonPath("$.content[*].content", contains("둘째", "첫째")))
                .andExpect(jsonPath("$.content[*].partner", contains("b", "b")));
        received(b).andExpect(jsonPath("$.content[*].content", contains("둘째", "첫째")))
                .andExpect(jsonPath("$.content[*].partner", contains("a", "a")))
                .andExpect(jsonPath("$.content[0].partnerId").value(a.id()));
        received(a).andExpect(jsonPath("$.totalElements").value(0));
        sent(b).andExpect(jsonPath("$.totalElements").value(0));
        as(b, get("/api/members/me/notifications/unread-count")).andExpect(jsonPath("$.count").value(0)); // 알림은 만들지 않는다
    }

    @Test
    void 보낼_수_없는_경우의_상태_코드() throws Exception {
        User a = user("a@msg-errors.com");
        User b = user("b@msg-errors.com");
        User gone = user("gone@msg-errors.com");
        withdraw(gone).andExpect(status().isNoContent());

        send(a, b.id(), "  ").andExpect(status().isBadRequest());
        send(a, b.id(), "가".repeat(1001)).andExpect(status().isBadRequest());
        send(a, a.id(), "나에게").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("recipientId: 자기 자신에게는 쪽지를 보낼 수 없습니다."));
        send(a, 999_999_999L, "없는 회원").andExpect(status().isNotFound());
        send(a, gone.id(), "탈퇴한 회원").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("탈퇴한 회원입니다."));
        block(a, b);
        send(a, b.id(), "차단한 회원").andExpect(status().isConflict());
        sent(a).andExpect(jsonPath("$.totalElements").value(0));

        // 실패한 보내기는 한도에 세지 않는다
        as(a, delete("/api/members/" + b.id() + "/block")).andExpect(status().isNoContent());
        for (int i = 0; i < 5; i++) {
            sendOk(a, b, "가".repeat(1000));
        }
        send(a, b.id(), "여섯째").andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
    }

    @Test
    void 정지되거나_인증하지_않은_회원은_보내기만_403이다() throws Exception {
        User a = user("a@msg-forbidden.com");
        User b = user("b@msg-forbidden.com");
        long first = sendOk(b, a, "안녕");
        long second = sendOk(b, a, "또 안녕");

        jdbcTemplate.update("update member set email_verified_at = null where id = ?", a.id());
        send(a, b.id(), "미인증").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("이메일 인증이 필요합니다."));
        received(a).andExpect(jsonPath("$.totalElements").value(2));
        read(a, first).andExpect(status().isNoContent());
        remove(a, first).andExpect(status().isNoContent());

        // 정지가 인증보다 먼저다
        jdbcTemplate.update("update member set suspended = true, suspension_reason = '도배' where id = ?", a.id());
        send(a, b.id(), "정지").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("정지된 회원입니다. (영구 정지)"));
        read(a, second).andExpect(status().isNoContent());
        remove(a, second).andExpect(status().isNoContent());
    }

    @Test
    void 관리자는_보내기_한도가_없다() throws Exception {
        User admin = user("admin@msg-admin.com");
        User b = user("b@msg-admin.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where id = ?", admin.id());
        for (int i = 0; i < 7; i++) {
            sendOk(admin, b, "공지");
        }
    }

    @Test
    void 같은_회원이_동시에_보내도_한도만큼만_저장된다() throws Exception {
        User a = user("a@msg-limit-race.com");
        User b = user("b@msg-limit-race.com");

        List<Integer> statuses = runTogether(Collections.nCopies(8, () -> statusOf(send(a, b.id(), "동시"))));

        assertThat(statuses).containsOnly(201, 429);
        assertThat(Collections.frequency(statuses, 201)).isEqualTo(5);
        assertThat(rowsBetween(a, b)).isEqualTo(5);
    }

    @Test
    void 읽으면_안_읽은_수가_줄고_보낸_회원에게_읽음으로_보인다() throws Exception {
        User a = user("a@msg-read.com");
        User b = user("b@msg-read.com");
        long first = sendOk(a, b, "첫째");
        sendOk(a, b, "둘째");
        expectUnread(b, 2);
        expectUnread(a, 0);

        read(a, first).andExpect(status().isNotFound()); // 보낸 회원은 읽음으로 바꿀 수 없다
        expectUnread(b, 2);

        read(b, first).andExpect(status().isNoContent());
        Object readAt = jdbcTemplate.queryForObject("select read_at from message where id = ?", Object.class, first);
        read(b, first).andExpect(status().isNoContent());
        assertThat(jdbcTemplate.queryForObject("select read_at from message where id = ?", Object.class, first))
                .isEqualTo(readAt); // 처음 읽은 시각 그대로
        expectUnread(b, 1);
        sent(a).andExpect(jsonPath("$.content[*].read", contains(false, true)));
        received(b).andExpect(jsonPath("$.content[*].read", contains(false, true)));
    }

    @Test
    void 한쪽이_지워도_상대에게는_남고_양쪽이_지우면_행이_없어진다() throws Exception {
        User a = user("a@msg-delete.com");
        User b = user("b@msg-delete.com");
        long bySenderFirst = sendOk(a, b, "보낸 쪽이 먼저");
        long byRecipientFirst = sendOk(a, b, "받은 쪽이 먼저");

        remove(a, bySenderFirst).andExpect(status().isNoContent());
        remove(a, bySenderFirst).andExpect(status().isNotFound()); // 이미 지움
        sent(a).andExpect(jsonPath("$.content[*].id", contains((int) byRecipientFirst)));
        received(b).andExpect(jsonPath("$.totalElements").value(2));

        remove(b, byRecipientFirst).andExpect(status().isNoContent());
        read(b, byRecipientFirst).andExpect(status().isNotFound()); // 지운 쪽지는 읽음으로 바꿀 수 없다
        expectUnread(b, 1); // 안 읽고 지운 쪽지는 세지 않는다
        received(b).andExpect(jsonPath("$.content[*].id", contains((int) bySenderFirst)));
        sent(a).andExpect(jsonPath("$.totalElements").value(1));

        remove(b, bySenderFirst).andExpect(status().isNoContent());
        remove(a, byRecipientFirst).andExpect(status().isNoContent());
        assertThat(rows(bySenderFirst)).isZero();
        assertThat(rows(byRecipientFirst)).isZero();
    }

    @Test
    void 양쪽이_동시에_지워도_행이_남지_않는다() throws Exception {
        User a = user("a@msg-delete-race.com");
        User b = user("b@msg-delete-race.com");
        for (int round = 0; round < 20; round++) {
            long id = insert(a, b);
            List<Integer> statuses = runTogether(List.of(
                    () -> statusOf(remove(a, id)), () -> statusOf(remove(b, id))));

            assertThat(statuses).as("round %d", round).containsExactly(204, 204);
            assertThat(rows(id)).as("round %d", round).isZero();
        }
    }

    @Test
    void 남의_쪽지는_관리자에게도_보이지_않고_404다() throws Exception {
        User a = user("a@msg-other.com");
        User b = user("b@msg-other.com");
        User admin = user("admin@msg-other.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where id = ?", admin.id());
        long id = sendOk(a, b, "비밀");

        received(admin).andExpect(jsonPath("$.totalElements").value(0));
        sent(admin).andExpect(jsonPath("$.totalElements").value(0));
        read(admin, id).andExpect(status().isNotFound());
        remove(admin, id).andExpect(status().isNotFound());
        read(b, 999_999_999L).andExpect(status().isNotFound());
        remove(b, 999_999_999L).andExpect(status().isNotFound());
        received(b).andExpect(jsonPath("$.content[0].read").value(false));
    }

    @Test
    void 나를_차단한_회원에게_보내도_드러나지_않고_상대에게는_나오지_않는다() throws Exception {
        User a = user("a@msg-blocked.com");
        User b = user("b@msg-blocked.com");
        long before = sendOk(a, b, "차단 전");
        block(b, a);
        send(a, b.id(), "차단 뒤").andExpect(status().isCreated())
                .andExpect(jsonPath("$.partner").value("b"))
                .andExpect(jsonPath("$.partnerId").value(b.id()))
                .andExpect(jsonPath("$.read").value(false));

        sent(a).andExpect(jsonPath("$.content[*].content", contains("차단 뒤", "차단 전")));
        received(b).andExpect(jsonPath("$.content[*].id", contains((int) before))); // 차단 전에 받은 쪽지는 그대로
        expectUnread(b, 1);

        as(b, delete("/api/members/" + a.id() + "/block")).andExpect(status().isNoContent());
        received(b).andExpect(jsonPath("$.totalElements").value(1)); // 풀어도 나타나지 않는다

        // 차단된 보내기도 한도에 세어, 한도로도 차단을 알 수 없다
        block(b, a);
        for (int i = 0; i < 3; i++) {
            sendOk(a, b, "더");
        }
        send(a, b.id(), "여섯째").andExpect(status().isTooManyRequests());

        long hidden = jdbcTemplate.queryForObject("select max(id) from message where sender_id = ?", Long.class, a.id());
        read(b, hidden).andExpect(status().isNotFound());
        remove(b, hidden).andExpect(status().isNotFound());
        remove(a, hidden).andExpect(status().isNoContent());
        assertThat(rows(hidden)).isZero(); // 상대가 이미 지운 것으로 저장돼 내가 지우면 행이 없어진다
    }

    @Test
    void 서로_차단했으면_내가_차단한_것만_보고_409다() throws Exception {
        User a = user("a@msg-mutual.com");
        User b = user("b@msg-mutual.com");
        block(a, b);
        block(b, a);

        send(a, b.id(), "서로 차단").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("차단한 회원에게는 쪽지를 보낼 수 없습니다. 먼저 차단을 해제해 주세요."));
        assertThat(rowsBetween(a, b)).isZero();
    }

    @Test
    void 자기_자신은_한도보다_먼저이고_없는_회원과_차단은_한도_다음에_본다() throws Exception {
        User a = user("a@msg-order.com");
        User b = user("b@msg-order.com");
        for (int i = 0; i < 5; i++) {
            sendOk(a, b, "한도까지");
        }
        block(a, b);

        send(a, a.id(), "나에게").andExpect(status().isBadRequest());
        send(a, 999_999_999L, "없는 회원").andExpect(status().isTooManyRequests());
        send(a, b.id(), "차단한 회원").andExpect(status().isTooManyRequests());
    }

    @Test
    void 탈퇴하면_내_쪽지함이_비고_상대에게는_탈퇴한_회원으로_남는다() throws Exception {
        User a = user("a@msg-withdraw.com");
        User b = user("b@msg-withdraw.com");
        User c = user("c@msg-withdraw.com");
        long sentToB = sendOk(a, b, "보낸 쪽지");
        long fromB = sendOk(b, a, "받은 쪽지");
        long deletedByB = sendOk(a, b, "b가 지운 쪽지");
        remove(b, deletedByB).andExpect(status().isNoContent());
        long unrelated = sendOk(b, c, "상관없는 쪽지");

        withdraw(a).andExpect(status().isNoContent());

        received(b).andExpect(jsonPath("$.content[*].id", contains((int) sentToB)))
                .andExpect(jsonPath("$.content[0].partner").value("탈퇴한 회원"))
                .andExpect(jsonPath("$.content[0].partnerId").value(nullValue()))
                .andExpect(jsonPath("$.content[0].content").value("보낸 쪽지"));
        sent(b).andExpect(jsonPath("$.content[*].id", contains((int) unrelated, (int) fromB)))
                .andExpect(jsonPath("$.content[1].partner").value("탈퇴한 회원"))
                .andExpect(jsonPath("$.content[1].partnerId").value(nullValue()));
        assertThat(rows(deletedByB)).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from message where (sender_id = ? and sender_deleted_at "
                + "is null) or (recipient_id = ? and recipient_deleted_at is null)", Long.class, a.id(), a.id())).isZero();

        remove(b, sentToB).andExpect(status().isNoContent());
        remove(b, fromB).andExpect(status().isNoContent());
        assertThat(rowsBetween(a, b)).isZero();
        received(c).andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void 쪽지를_주고받은_두_회원이_동시에_탈퇴해도_500이_없고_쪽지가_남지_않는다() throws Exception {
        for (int round = 0; round < 5; round++) {
            User a = user("a@msg-withdraw-race" + round + ".com");
            User b = user("b@msg-withdraw-race" + round + ".com");
            for (int i = 0; i < 20; i++) {
                insert(a, b);
                insert(b, a);
            }
            List<Integer> statuses = runTogether(List.of(() -> statusOf(withdraw(a)), () -> statusOf(withdraw(b))));

            assertThat(statuses).as("round %d", round).containsExactly(204, 204);
            assertThat(rowsBetween(a, b)).as("round %d", round).isZero();
        }
    }

    @Test
    void 두_회원이_서로에게_동시에_보내도_500이_없다() throws Exception {
        for (int round = 0; round < 5; round++) {
            User a = user("a@msg-cross" + round + ".com");
            User b = user("b@msg-cross" + round + ".com");
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                tasks.add(() -> statusOf(send(a, b.id(), "a가 b에게")));
                tasks.add(() -> statusOf(send(b, a.id(), "b가 a에게")));
            }

            assertThat(runTogether(tasks)).as("round %d", round).containsOnly(201);
            assertThat(rowsBetween(a, b)).isEqualTo(8);
        }
    }

    @Test
    void 목록의_쿼리_수는_쪽지_수와_상관없이_같다() throws Exception {
        User me = user("me@msg-query.com");
        User first = user("first@msg-query.com");
        insert(first, me);
        insert(me, first);
        insert(first, me); // 한 번 더 넣어 size=1에서도 전체 수 쿼리가 나가게 한다
        insert(me, first);
        long receivedOne = queryCount(me, "received", 1);
        long sentOne = queryCount(me, "sent", 1);

        for (int i = 0; i < 6; i++) {
            User other = user("other" + i + "@msg-query.com");
            insert(other, me);
            insert(me, other);
        }

        assertThat(queryCount(me, "received", 7)).isEqualTo(receivedOne);
        assertThat(queryCount(me, "sent", 7)).isEqualTo(sentOne);
    }

    private long queryCount(User user, String box, int size) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            as(user, get("/api/members/me/messages/" + box).param("size", String.valueOf(size)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(size));
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }
}
