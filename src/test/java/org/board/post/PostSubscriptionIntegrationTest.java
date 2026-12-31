package org.board.post;

import org.board.member.MemberFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Timestamp;
import java.time.Instant;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 글 구독(docs/61): 로그인부터 상세·알림까지, 그리고 동시 구독·댓글·글 삭제·탈퇴와 겹쳐도 500이 아니고 남는 데이터가 없다. */
@SpringBootTest(properties = {"board.write-limit.post=1000", "board.write-limit.comment=1000"})
@AutoConfigureMockMvc
class PostSubscriptionIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private record User(long id, MockHttpSession session) {
    }

    private User user(String email) throws Exception {
        String body = mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "회원"}
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        MockHttpSession session = (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
        return new User(Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1")), session);
    }

    private int statusOf(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.session(user.session())).andReturn().getResponse().getStatus();
    }

    private long createPost(User user) throws Exception {
        String body = mockMvc.perform(post("/api/posts").session(user.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
    }

    private int subscribe(User user, long postId) throws Exception {
        return statusOf(user, post("/api/posts/" + postId + "/subscription"));
    }

    private int comment(User user, long postId) throws Exception {
        return statusOf(user, post("/api/posts/" + postId + "/comments").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"content": "댓글"}
                        """));
    }

    private int withdraw(User user) throws Exception {
        return statusOf(user, delete("/api/members/me").contentType(MediaType.APPLICATION_JSON).content("""
                {"password": "password1"}
                """));
    }

    private long rows(String table, long postId) {
        return jdbcTemplate.queryForObject("select count(*) from " + table + " where post_id = ?", Long.class, postId);
    }

    private long subscribedNotifications(User user) {
        return jdbcTemplate.queryForObject("select count(*) from notification where recipient_id = ?"
                + " and type = 'SUBSCRIBED_COMMENT'", Long.class, user.id());
    }

    private List<Integer> concurrently(List<Callable<Integer>> requests) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(requests.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> request : requests) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return request.call();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(10, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 구독하면_상세의_subscribed가_true이고_새_댓글의_알림을_받으며_취소하면_false다() throws Exception {
        User writer = user("writer@sub-flow.com");
        User reader = user("reader@sub-flow.com");
        long postId = createPost(writer);
        String url = "/api/posts/" + postId;

        assertThat(subscribe(writer, postId)).isEqualTo(400);
        assertThat(subscribe(reader, postId)).isEqualTo(204);
        mockMvc.perform(get(url).session(reader.session())).andExpect(jsonPath("$.subscribed").value(true))
                .andExpect(jsonPath("$.bookmarked").value(false)); // 스크랩과 별개
        mockMvc.perform(get(url).session(writer.session())).andExpect(jsonPath("$.subscribed").value(false));
        mockMvc.perform(get(url)).andExpect(jsonPath("$.subscribed").value(false));
        mockMvc.perform(get("/api/posts").session(reader.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].subscribed").doesNotExist()); // 상세에만 넣는다
        mockMvc.perform(get("/api/members/me/subscriptions").session(reader.session()))
                .andExpect(jsonPath("$.content[0].id").value((int) postId));

        assertThat(comment(writer, postId)).isEqualTo(201); // 글 작성자의 댓글도 알린다
        mockMvc.perform(get("/api/members/me/notifications").session(reader.session()))
                .andExpect(jsonPath("$.content[0].type").value("SUBSCRIBED_COMMENT"))
                .andExpect(jsonPath("$.content[0].postId").value((int) postId))
                .andExpect(jsonPath("$.content[0].read").value(false));

        assertThat(statusOf(reader, delete(url + "/subscription"))).isEqualTo(204);
        mockMvc.perform(get(url).session(reader.session())).andExpect(jsonPath("$.subscribed").value(false));
    }

    @Test
    void 정지되거나_미인증인_회원도_구독할_수_있다() throws Exception {
        long postId = createPost(user("writer@sub-limited.com"));
        User suspended = user("suspended@sub-limited.com");
        User unverified = user("unverified@sub-limited.com");
        jdbcTemplate.update("update member set suspended = true, suspended_until = ? where id = ?",
                Timestamp.from(Instant.now().plusSeconds(86_400)), suspended.id());
        jdbcTemplate.update("update member set email_verified_at = null where id = ?", unverified.id());

        assertThat(subscribe(suspended, postId)).isEqualTo(204);
        assertThat(subscribe(unverified, postId)).isEqualTo(204);
    }

    @Test
    void 탈퇴하면_구독이_지워지고_그_뒤의_댓글은_알리지_않는다() throws Exception {
        User writer = user("writer@sub-leave.com");
        User leaver = user("leaver@sub-leave.com");
        long postId = createPost(writer);
        assertThat(subscribe(leaver, postId)).isEqualTo(204);

        assertThat(withdraw(leaver)).isEqualTo(204);

        assertThat(rows("post_subscription", postId)).isZero();
        assertThat(comment(writer, postId)).isEqualTo(201);
        assertThat(subscribedNotifications(leaver)).isZero();
    }

    @Test
    void 같은_회원이_동시에_여러_번_구독해도_한_번만_저장된다() throws Exception {
        User reader = user("reader@sub-dup.com");
        long postId = createPost(user("writer@sub-dup.com"));

        assertThat(concurrently(Collections.nCopies(8, () -> subscribe(reader, postId)))).containsOnly(204);

        assertThat(rows("post_subscription", postId)).isEqualTo(1);
    }

    @Test
    void 같은_글에_동시에_댓글이_달려도_안_읽은_구독_알림은_하나다() throws Exception {
        User reader = user("reader@sub-burst.com");
        long postId = createPost(user("writer@sub-burst.com"));
        assertThat(subscribe(reader, postId)).isEqualTo(204);
        List<Callable<Integer>> requests = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            User commenter = user("commenter" + i + "@sub-burst.com");
            requests.add(() -> comment(commenter, postId));
        }

        assertThat(concurrently(requests)).containsOnly(201);

        assertThat(subscribedNotifications(reader)).isEqualTo(1);
    }

    @Test
    void 구독과_댓글이_글_삭제와_겹쳐도_500이_없고_지워진_글의_데이터가_남지_않는다() throws Exception {
        User writer = user("writer@sub-race.com");
        User commenter = user("commenter@sub-race.com");
        User subscribed = user("subscribed@sub-race.com");
        User reader = user("reader@sub-race.com");
        for (int round = 0; round < 20; round++) {
            long postId = createPost(writer);
            assertThat(subscribe(subscribed, postId)).isEqualTo(204);

            List<Integer> statuses = concurrently(List.of(
                    () -> statusOf(writer, delete("/api/posts/" + postId)),
                    () -> subscribe(reader, postId),
                    () -> comment(commenter, postId)));

            assertThat(statuses.get(0)).as("round %d delete", round).isEqualTo(204);
            assertThat(statuses.get(1)).as("round %d subscribe", round).isIn(204, 404);
            assertThat(statuses.get(2)).as("round %d comment", round).isIn(201, 404);
            assertThat(rows("post_subscription", postId)).as("round %d subscriptions", round).isZero();
            assertThat(rows("notification", postId)).as("round %d notifications", round).isZero();
        }
    }

    @Test
    void 구독자의_탈퇴와_구독_댓글이_겹쳐도_500이_없고_탈퇴한_회원의_구독이_남지_않는다() throws Exception {
        User writer = user("writer@sub-withdraw.com");
        User commenter = user("commenter@sub-withdraw.com");
        for (int round = 0; round < 10; round++) {
            User leaver = user("leaver" + round + "@sub-withdraw.com");
            long first = createPost(writer);
            long second = createPost(writer);
            assertThat(subscribe(leaver, first)).isEqualTo(204);

            List<Integer> statuses = concurrently(List.of(
                    () -> withdraw(leaver),
                    () -> subscribe(leaver, second),
                    () -> comment(commenter, first)));

            assertThat(statuses.get(0)).as("round %d withdraw", round).isEqualTo(204);
            assertThat(statuses.get(1)).as("round %d subscribe", round).isIn(204, 401);
            assertThat(statuses.get(2)).as("round %d comment", round).isEqualTo(201);
            assertThat(rows("post_subscription", first) + rows("post_subscription", second))
                    .as("round %d subscriptions", round).isZero();
        }
    }

    @Test
    void 알림을_받은_구독자의_탈퇴가_글_삭제와_겹쳐도_둘_다_204이고_남는_데이터가_없다() throws Exception {
        User writer = user("writer@sub-both.com");
        User commenter = user("commenter@sub-both.com");
        for (int round = 0; round < 10; round++) {
            User leaver = user("leaver" + round + "@sub-both.com");
            long postId = createPost(writer);
            assertThat(subscribe(leaver, postId)).isEqualTo(204);
            assertThat(comment(commenter, postId)).isEqualTo(201);
            assertThat(subscribedNotifications(leaver)).isEqualTo(1);

            List<Integer> statuses = concurrently(List.of(
                    () -> withdraw(leaver),
                    () -> statusOf(writer, delete("/api/posts/" + postId))));

            assertThat(statuses).as("round %d", round).containsOnly(204);
            assertThat(rows("post_subscription", postId)).as("round %d subscriptions", round).isZero();
            assertThat(rows("notification", postId)).as("round %d notifications", round).isZero();
        }
    }
}
