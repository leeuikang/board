package org.board.poll;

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

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 투표(docs/54). */
@SpringBootTest
@AutoConfigureMockMvc
class PollIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    private MockHttpSession login(String email, boolean verified) throws Exception {
        mockMvc.perform(json(post("/api/members"), """
                {"email": "%s", "password": "password1", "nickname": "회원"}
                """.formatted(email))).andExpect(status().isCreated());
        if (verified) {
            MemberFixtures.verifyEmail(jdbcTemplate, email);
        }
        return (MockHttpSession) mockMvc.perform(json(post("/api/auth/login"), """
                {"email": "%s", "password": "password1"}
                """.formatted(email))).andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    private MockHttpSession login(String email) throws Exception {
        return login(email, true);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions write(MockHttpSession session, String poll) throws Exception {
        return mockMvc.perform(json(post("/api/posts").session(session), """
                {"board": "FREE", "title": "제목", "content": "본문", "poll": %s}
                """.formatted(poll)));
    }

    private long writePoll(MockHttpSession session, boolean multiple) throws Exception {
        return idOf(write(session, "{\"options\": [\"가\", \"나\", \"다\"], \"multiple\": " + multiple + "}")
                .andExpect(status().isCreated()));
    }

    private static long idOf(ResultActions result) throws Exception {
        return Long.parseLong(result.andReturn().getResponse().getContentAsString()
                .replaceAll("(?s)^\\{\"id\":([0-9]+).*", "$1"));
    }

    private List<Long> options(long postId) {
        return jdbcTemplate.queryForList("select o.id from poll_option o join poll p on o.poll_id = p.id "
                + "where p.post_id = ? order by o.id", Long.class, postId);
    }

    private ResultActions vote(MockHttpSession session, long postId, Long... optionIds) throws Exception {
        return mockMvc.perform(json(put("/api/posts/" + postId + "/poll/vote").session(session),
                "{\"optionIds\": " + Arrays.toString(optionIds) + "}"));
    }

    private ResultActions cancel(MockHttpSession session, long postId) throws Exception {
        return mockMvc.perform(delete("/api/posts/" + postId + "/poll/vote").session(session));
    }

    private void close(long postId) {
        jdbcTemplate.update("update poll set ends_at = dateadd(minute, -1, current_timestamp) where post_id = ?", postId);
    }

    /** 저장된 수가 실제 투표 기록과 같은지 보고, 항목별 득표수를 돌려준다. */
    private List<Long> checkedCounts(long postId) {
        List<Long> stored = jdbcTemplate.queryForList("select o.vote_count from poll_option o join poll p "
                + "on o.poll_id = p.id where p.post_id = ? order by o.id", Long.class, postId);
        List<Long> actual = options(postId).stream().map(id -> jdbcTemplate.queryForObject(
                "select count(*) from poll_vote where poll_option_id = ?", Long.class, id)).toList();
        assertThat(stored).isEqualTo(actual);
        assertThat(jdbcTemplate.queryForObject("select voter_count from poll where post_id = ?", Long.class, postId))
                .isEqualTo(jdbcTemplate.queryForObject("select count(distinct v.member_id) from poll_vote v "
                        + "join poll_option o on v.poll_option_id = o.id join poll p on o.poll_id = p.id "
                        + "where p.post_id = ?", Long.class, postId));
        return stored;
    }

    @Test
    void 투표를_붙인_글의_상세에_항목이_보낸_순서대로_나오고_없으면_null이다() throws Exception {
        MockHttpSession writer = login("writer@poll-create.com");
        String endsAt = Instant.now().plus(Duration.ofDays(1)).toString();
        long id = idOf(write(writer, "{\"options\": [\" 짬뽕 \", \"짜장\"], \"endsAt\": \"" + endsAt + "\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.poll.options[*].text").value(contains("짬뽕", "짜장"))));

        mockMvc.perform(get("/api/posts/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.poll.options[*].text").value(contains("짬뽕", "짜장")))
                .andExpect(jsonPath("$.poll.options[0].voteCount").value(0))
                .andExpect(jsonPath("$.poll.multiple").value(false))
                .andExpect(jsonPath("$.poll.endsAt").isNotEmpty())
                .andExpect(jsonPath("$.poll.closed").value(false))
                .andExpect(jsonPath("$.poll.voterCount").value(0))
                .andExpect(jsonPath("$.poll.myOptionIds").value(empty()));
        long plain = idOf(write(writer, "null").andExpect(status().isCreated())
                .andExpect(jsonPath("$.poll").value(nullValue())));
        mockMvc.perform(get("/api/posts/" + plain)).andExpect(jsonPath("$.poll").value(nullValue()));
    }

    @Test
    void 잘못된_투표면_400이고_글도_만들어지지_않는다() throws Exception {
        MockHttpSession writer = login("writer@poll-invalid.com");
        String eleven = IntStream.range(0, 11).mapToObj(i -> "\"" + i + "\"").collect(Collectors.joining(",", "[", "]"));
        for (String options : List.of("null", "[]", "[\"하나\"]", eleven, "[\"가\", \" \"]", "[\"가\", null]",
                "[\"가\", \"" + "나".repeat(51) + "\"]", "[\"가\", \" 가 \"]")) {
            write(writer, "{\"options\": " + options + "}").andExpect(status().isBadRequest());
        }
        write(writer, "{\"options\": [\"가\", \" 가 \"]}")
                .andExpect(jsonPath("$.message").value("poll.options: 같은 항목이 있습니다."));
        write(writer, "{\"options\": [\"가\", \"나\"], \"endsAt\": \"2027-01-01T00:00:00\"}")
                .andExpect(status().isBadRequest()); // 시간대가 없다
        for (Duration after : List.of(Duration.ofMinutes(-5), Duration.ofMinutes(9), Duration.ofDays(366))) {
            write(writer, "{\"options\": [\"가\", \"나\"], \"endsAt\": \"" + Instant.now().plus(after) + "\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("poll.endsAt: 마감은 10분 뒤부터 1년 뒤까지여야 합니다."));
        }
        mockMvc.perform(get("/api/members/me/posts").session(writer)).andExpect(jsonPath("$.totalElements").value(0));

        String ten = IntStream.range(0, 10).mapToObj(i -> "\"" + "가".repeat(49) + i + "\"")
                .collect(Collectors.joining(",", "[", "]"));
        write(writer, "{\"options\": " + ten + "}").andExpect(status().isCreated());
    }

    @Test
    void 투표하고_바꾸고_취소하면_수가_실제_기록과_같다() throws Exception {
        MockHttpSession writer = login("writer@poll-vote.com");
        MockHttpSession voter = login("voter@poll-vote.com");
        long post = writePoll(writer, true);
        List<Long> o = options(post);

        vote(writer, post, o.get(0)).andExpect(status().isOk()); // 작성자도 투표한다
        vote(voter, post, o.get(1), o.get(0), o.get(0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.voterCount").value(2))
                .andExpect(jsonPath("$.options[*].voteCount").value(contains(2, 1, 0)))
                .andExpect(jsonPath("$.myOptionIds").value(contains(o.get(0).intValue(), o.get(1).intValue())));
        assertThat(checkedCounts(post)).containsExactly(2L, 1L, 0L);

        for (int i = 0; i < 2; i++) { // 같은 값을 다시 보내도 그대로다
            vote(voter, post, o.get(1), o.get(2)).andExpect(status().isOk());
            assertThat(checkedCounts(post)).containsExactly(1L, 1L, 1L);
        }
        mockMvc.perform(get("/api/posts/" + post).session(voter))
                .andExpect(jsonPath("$.poll.myOptionIds").value(contains(o.get(1).intValue(), o.get(2).intValue())));
        mockMvc.perform(get("/api/posts/" + post)) // 결과는 누구에게나, 누가 골랐는지는 아무에게도
                .andExpect(jsonPath("$.poll.voterCount").value(2))
                .andExpect(jsonPath("$.poll.length()").value(6))
                .andExpect(jsonPath("$.poll.options[0].length()").value(3))
                .andExpect(jsonPath("$.poll.myOptionIds").value(empty()));

        for (int i = 0; i < 2; i++) {
            cancel(voter, post).andExpect(status().isNoContent());
            assertThat(checkedCounts(post)).containsExactly(1L, 0L, 0L);
        }
    }

    @Test
    void 고를_수_없는_값이면_400이고_이전_표가_그대로다() throws Exception {
        MockHttpSession writer = login("writer@poll-bad-vote.com");
        long post = writePoll(writer, false);
        long other = writePoll(writer, false);
        List<Long> o = options(post);
        vote(writer, post, o.get(0)).andExpect(status().isOk());

        vote(writer, post, o.get(0), o.get(1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("optionIds: 하나만 고를 수 있는 투표입니다."));
        vote(writer, post, options(other).get(0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("optionIds: 이 투표에 없는 항목입니다."));
        vote(writer, post).andExpect(status().isBadRequest());
        vote(writer, post, (Long) null).andExpect(status().isBadRequest());

        assertThat(checkedCounts(post)).containsExactly(1L, 0L, 0L);
        vote(writer, post, o.get(1)).andExpect(status().isOk());
        assertThat(checkedCounts(post)).containsExactly(0L, 1L, 0L);
    }

    @Test
    void 마감_뒤에는_투표와_취소가_409이고_결과는_보인다() throws Exception {
        MockHttpSession writer = login("writer@poll-closed.com");
        long post = writePoll(writer, false);
        List<Long> o = options(post);
        vote(writer, post, o.get(0)).andExpect(status().isOk());
        close(post);

        vote(writer, post, o.get(1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("마감된 투표입니다."));
        cancel(writer, post).andExpect(status().isConflict());
        mockMvc.perform(get("/api/posts/" + post)).andExpect(jsonPath("$.poll.closed").value(true))
                .andExpect(jsonPath("$.poll.options[0].voteCount").value(1));
        assertThat(checkedCounts(post)).containsExactly(1L, 0L, 0L);
    }

    @Test
    void 없는_글과_투표_없는_글은_404_비로그인은_401_미인증은_403_정지는_된다() throws Exception {
        MockHttpSession writer = login("writer@poll-access.com");
        long post = writePoll(writer, false);
        Long option = options(post).get(0);
        long plain = idOf(write(writer, "null"));

        vote(writer, 999_999_999L, option).andExpect(status().isNotFound());
        vote(writer, plain, option).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("투표를 찾을 수 없습니다."));
        cancel(writer, plain).andExpect(status().isNotFound());
        cancel(writer, 999_999_999L).andExpect(status().isNotFound());
        mockMvc.perform(json(put("/api/posts/" + post + "/poll/vote"), "{\"optionIds\": [" + option + "]}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/posts/" + post + "/poll/vote")).andExpect(status().isUnauthorized());
        MockHttpSession unverified = login("new@poll-access.com", false);
        vote(unverified, post, option).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("이메일 인증이 필요합니다."));
        cancel(unverified, post).andExpect(status().isNoContent()); // 취소는 인증 여부를 보지 않는다

        MockHttpSession suspended = login("suspended@poll-access.com");
        jdbcTemplate.update("update member set suspended = true where email = 'suspended@poll-access.com'");
        vote(suspended, post, option).andExpect(status().isOk());
        write(suspended, "{\"options\": [\"가\", \"나\"]}").andExpect(status().isForbidden());
    }

    @Test
    void 숨긴_글이면_남에게는_투표가_가려지고_404이며_작성자와_관리자는_된다() throws Exception {
        MockHttpSession writer = login("writer@poll-hidden.com");
        MockHttpSession other = login("other@poll-hidden.com");
        MockHttpSession admin = login("admin@poll-hidden.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where email = 'admin@poll-hidden.com'");
        long post = writePoll(writer, false);
        Long option = options(post).get(0);
        jdbcTemplate.update("update post set hidden_at = current_timestamp where id = ?", post);

        for (MockHttpServletRequestBuilder view : List.of(get("/api/posts/" + post),
                get("/api/posts/" + post).session(other))) {
            mockMvc.perform(view).andExpect(jsonPath("$.hidden").value(true))
                    .andExpect(jsonPath("$.poll").value(nullValue()));
        }
        vote(other, post, option).andExpect(status().isNotFound());
        cancel(other, post).andExpect(status().isNotFound());
        for (MockHttpSession session : List.of(writer, admin)) {
            mockMvc.perform(get("/api/posts/" + post).session(session))
                    .andExpect(jsonPath("$.poll.options.length()").value(3));
            vote(session, post, option).andExpect(status().isOk());
        }
    }

    @Test
    void 글을_고쳐도_투표가_그대로이고_투표한_회원이_탈퇴해도_표가_남는다() throws Exception {
        MockHttpSession writer = login("writer@poll-keep.com");
        MockHttpSession voter = login("voter@poll-keep.com");
        long post = writePoll(writer, false);
        List<Long> o = options(post);
        vote(voter, post, o.get(2)).andExpect(status().isOk());
        vote(writer, post, o.get(0)).andExpect(status().isOk());

        mockMvc.perform(json(put("/api/posts/" + post).session(writer), "{\"title\": \"새 제목\", \"content\": \"새 본문\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.poll.voterCount").value(2))
                .andExpect(jsonPath("$.poll.myOptionIds").value(contains(o.get(0).intValue())));
        mockMvc.perform(json(delete("/api/members/me").session(voter), "{\"password\": \"password1\"}"))
                .andExpect(status().isNoContent());

        assertThat(checkedCounts(post)).containsExactly(1L, 0L, 1L);
    }

    @Test
    void 상세의_쿼리_수는_항목과_투표_수와_무관하고_투표가_없으면_두_번_적다() throws Exception {
        MockHttpSession writer = login("writer@poll-query.com");
        long plain = idOf(write(writer, "null"));
        long small = idOf(write(writer, "{\"options\": [\"가\", \"나\"], \"multiple\": true}"));
        long large = idOf(write(writer, "{\"options\": [\"1\",\"2\",\"3\",\"4\",\"5\",\"6\",\"7\",\"8\"], \"multiple\": true}"));
        vote(writer, large, options(large).toArray(Long[]::new)).andExpect(status().isOk());
        vote(login("voter@poll-query.com"), large, options(large).get(0)).andExpect(status().isOk());

        long base = queryCount(plain, writer);
        assertThat(queryCount(small, writer)).isEqualTo(base + 2); // 항목, 내가 고른 항목
        assertThat(queryCount(large, writer)).isEqualTo(base + 2);
    }

    private long queryCount(long postId, MockHttpSession session) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            mockMvc.perform(get("/api/posts/" + postId).session(session)).andExpect(status().isOk()); // 조회수 기록 뒤의 조회를 잰다
            statistics.clear();
            mockMvc.perform(get("/api/posts/" + postId).session(session)).andExpect(status().isOk());
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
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
    void 여러_회원과_같은_회원이_동시에_투표해도_수가_어긋나지_않는다() throws Exception {
        MockHttpSession a = login("a@poll-race.com");
        MockHttpSession b = login("b@poll-race.com");
        MockHttpSession c = login("c@poll-race.com");
        for (int round = 0; round < 5; round++) {
            long post = writePoll(a, false);
            List<Long> o = options(post);
            List<Integer> statuses = runTogether(List.of(
                    () -> vote(a, post, o.get(0)).andReturn().getResponse().getStatus(),
                    () -> vote(a, post, o.get(1)).andReturn().getResponse().getStatus(),
                    () -> vote(a, post, o.get(1)).andReturn().getResponse().getStatus(),
                    () -> vote(b, post, o.get(0)).andReturn().getResponse().getStatus(),
                    () -> vote(c, post, o.get(0)).andReturn().getResponse().getStatus()));

            assertThat(statuses).as("round %d", round).containsOnly(200);
            List<Long> counts = checkedCounts(post);
            assertThat(counts.stream().mapToLong(Long::longValue).sum()).isEqualTo(3); // 회원마다 한 표
        }
    }

    @Test
    void 같은_회원의_투표와_취소가_겹쳐도_수가_어긋나지_않는다() throws Exception {
        MockHttpSession writer = login("writer@poll-cancel-race.com");
        for (int round = 0; round < 10; round++) {
            long post = writePoll(writer, false);
            List<Long> o = options(post);
            vote(writer, post, o.get(0)).andExpect(status().isOk());
            List<Integer> statuses = runTogether(List.of(
                    () -> vote(writer, post, o.get(1)).andReturn().getResponse().getStatus(),
                    () -> cancel(writer, post).andReturn().getResponse().getStatus(),
                    () -> cancel(writer, post).andReturn().getResponse().getStatus()));

            assertThat(statuses).as("round %d", round).containsExactly(200, 204, 204);
            assertThat(checkedCounts(post)).isIn(List.of(0L, 0L, 0L), List.of(0L, 1L, 0L));
        }
    }

    @Test
    void 투표_취소와_글_삭제가_겹쳐도_500이_없다() throws Exception {
        MockHttpSession writer = login("writer@poll-cancel-delete.com");
        MockHttpSession voter = login("voter@poll-cancel-delete.com");
        for (int round = 0; round < 10; round++) {
            long post = writePoll(writer, false);
            vote(voter, post, options(post).get(0)).andExpect(status().isOk());
            List<Integer> statuses = runTogether(List.of(
                    () -> cancel(voter, post).andReturn().getResponse().getStatus(),
                    () -> mockMvc.perform(delete("/api/posts/" + post).session(writer)).andReturn().getResponse().getStatus()));

            assertThat(statuses.get(0)).as("round %d cancel", round).isIn(204, 404);
            assertThat(statuses.get(1)).as("round %d delete", round).isEqualTo(204);
            assertThat(options(post)).isEmpty();
        }
    }

    @Test
    void 투표와_글_삭제가_겹쳐도_500이_없고_투표_기록이_남지_않는다() throws Exception {
        MockHttpSession writer = login("writer@poll-delete.com");
        MockHttpSession voter = login("voter@poll-delete.com");
        for (int round = 0; round < 10; round++) {
            long post = writePoll(writer, false);
            List<Long> o = options(post);
            vote(writer, post, o.get(0)).andExpect(status().isOk());
            List<Integer> statuses = runTogether(List.of(
                    () -> vote(voter, post, o.get(1)).andReturn().getResponse().getStatus(),
                    () -> mockMvc.perform(delete("/api/posts/" + post).session(writer)).andReturn().getResponse().getStatus()));

            assertThat(statuses.get(0)).as("round %d vote", round).isIn(200, 404);
            assertThat(statuses.get(1)).as("round %d delete", round).isEqualTo(204);
            assertThat(options(post)).isEmpty();
            for (Long option : o) {
                assertThat(jdbcTemplate.queryForObject("select count(*) from poll_vote where poll_option_id = ?",
                        Long.class, option)).isZero();
            }
        }
    }
}
