package org.board.member;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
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

/** 팔로우(docs/60): 로그인부터 글 목록·프로필까지, 그리고 동시 팔로우·차단·탈퇴와 겹쳐도 500이 아니고 남는 데이터가 없다. */
@SpringBootTest
@AutoConfigureMockMvc
class MemberFollowIntegrationTest {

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

    private int follow(User user, long targetId) throws Exception {
        return statusOf(user, post("/api/members/" + targetId + "/follow"));
    }

    private int block(User user, long targetId) throws Exception {
        return statusOf(user, post("/api/members/" + targetId + "/block"));
    }

    private int withdraw(User user) throws Exception {
        return statusOf(user, delete("/api/members/me").contentType(MediaType.APPLICATION_JSON).content("""
                {"password": "password1"}
                """));
    }

    private long followRows(User follower, User followed) {
        return jdbcTemplate.queryForObject("select count(*) from member_follow where follower_id = ? and followed_id = ?",
                Long.class, follower.id(), followed.id());
    }

    private long followRowsOf(User user) {
        return jdbcTemplate.queryForObject("select count(*) from member_follow where follower_id = ? or followed_id = ?",
                Long.class, user.id(), user.id());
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
    void 팔로우하면_그_회원의_글이_모이고_프로필에_표시되며_차단하면_사라진다() throws Exception {
        User me = user("me@follow-flow.com");
        User writer = user("writer@follow-flow.com");
        mockMvc.perform(post("/api/posts").session(writer.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "follow-flow 글", "content": "본문"}
                                """))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/members/me/following/posts").session(me.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        assertThat(follow(me, writer.id())).isEqualTo(204);

        mockMvc.perform(get("/api/members/me/following/posts").session(me.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].title").value("follow-flow 글"));
        mockMvc.perform(get("/api/members/me/following").session(me.session()))
                .andExpect(jsonPath("$.content[0].memberId").value((int) writer.id()));
        mockMvc.perform(get("/api/members/" + writer.id()).session(me.session()))
                .andExpect(jsonPath("$.followed").value(true))
                .andExpect(jsonPath("$.followerCount").value(1));
        mockMvc.perform(get("/api/members/" + writer.id())) // 로그인하지 않음
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.followed").value(false))
                .andExpect(jsonPath("$.followerCount").value(1));
        mockMvc.perform(get("/api/members/" + me.id()).session(writer.session())) // 한쪽 방향
                .andExpect(jsonPath("$.followed").value(false))
                .andExpect(jsonPath("$.followerCount").value(0));
        // 팔로우와 새 글로 알림이 생기지 않는다
        assertThat(jdbcTemplate.queryForObject("select count(*) from notification where recipient_id in (?, ?)",
                Long.class, me.id(), writer.id())).isZero();

        assertThat(block(me, writer.id())).isEqualTo(204);
        mockMvc.perform(get("/api/members/me/following/posts").session(me.session()))
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/members/" + writer.id()).session(me.session()))
                .andExpect(jsonPath("$.followed").value(false))
                .andExpect(jsonPath("$.followerCount").value(0));
        assertThat(follow(me, writer.id())).isEqualTo(409);
    }

    @Test
    void 같은_회원이_동시에_여러_번_팔로우해도_한_번만_저장되고_204다() throws Exception {
        User me = user("me@follow-dup.com");
        User target = user("target@follow-dup.com");
        List<Callable<Integer>> requests = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            requests.add(() -> follow(me, target.id()));
        }

        assertThat(concurrently(requests)).containsOnly(204);
        assertThat(followRows(me, target)).isEqualTo(1);
    }

    @Test
    void 팔로우와_차단이_겹쳐도_둘_다_남지_않는다() throws Exception {
        User me = user("me@follow-block.com");
        User target = user("target@follow-block.com");
        for (int round = 0; round < 10; round++) {
            List<Integer> statuses = concurrently(List.of(() -> follow(me, target.id()), () -> block(me, target.id())));

            assertThat(statuses.get(0)).as("round %d", round).isIn(204, 409);
            assertThat(statuses.get(1)).as("round %d", round).isEqualTo(204);
            assertThat(followRows(me, target)).as("round %d", round).isZero();
            assertThat(statusOf(me, delete("/api/members/" + target.id() + "/block"))).isEqualTo(204);
        }
    }

    @Test
    void 서로_동시에_팔로우해도_둘_다_204다() throws Exception {
        User a = user("a@follow-mutual.com");
        User b = user("b@follow-mutual.com");
        for (int round = 0; round < 10; round++) {
            assertThat(concurrently(List.of(() -> follow(a, b.id()), () -> follow(b, a.id()))))
                    .as("round %d", round).containsOnly(204);
            statusOf(a, delete("/api/members/" + b.id() + "/follow"));
            statusOf(b, delete("/api/members/" + a.id() + "/follow"));
        }
    }

    @Test
    void 탈퇴하면_양쪽_방향의_팔로우가_지워지고_남의_팔로우는_남는다() throws Exception {
        User leaver = user("leaver@follow-leave.com");
        User other = user("other@follow-leave.com");
        User third = user("third@follow-leave.com");
        follow(leaver, other.id());
        follow(other, leaver.id());
        follow(third, leaver.id());
        follow(third, other.id());

        assertThat(withdraw(leaver)).isEqualTo(204);

        assertThat(followRowsOf(leaver)).isZero();
        assertThat(followRows(third, other)).isEqualTo(1);
        assertThat(follow(other, leaver.id())).isEqualTo(404);
    }

    @Test
    void 서로_팔로우한_두_회원이_동시에_탈퇴해도_500이_없고_팔로우가_남지_않는다() throws Exception {
        for (int round = 0; round < 5; round++) {
            User a = user("a@follow-withdraw" + round + ".com");
            User b = user("b@follow-withdraw" + round + ".com");
            follow(a, b.id());
            follow(b, a.id());

            assertThat(concurrently(List.of(() -> withdraw(a), () -> withdraw(b))))
                    .as("round %d", round).containsOnly(204);
            assertThat(followRowsOf(a) + followRowsOf(b)).as("round %d", round).isZero();
        }
    }

    @Test
    void 팔로우와_상대의_탈퇴가_겹쳐도_500이_없고_목록에_나오지_않는다() throws Exception {
        User me = user("me@follow-target-leaves.com");
        for (int round = 0; round < 5; round++) {
            User target = user("target@follow-target-leaves" + round + ".com");

            List<Integer> statuses = concurrently(List.of(() -> follow(me, target.id()), () -> withdraw(target)));

            assertThat(statuses.get(0)).as("round %d", round).isIn(204, 404);
            assertThat(statuses.get(1)).as("round %d", round).isEqualTo(204);
            // 정확히 겹치면 행은 남을 수 있지만(docs/60의 남는 한계) 보이지 않는다
            mockMvc.perform(get("/api/members/me/following").session(me.session()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(0));
        }
    }

    @Test
    void 팔로우한_회원이_새_글을_써도_알림이_생기지_않는다() throws Exception {
        User me = user("me@follow-new-post.com");
        User writer = user("writer@follow-new-post.com");
        assertThat(follow(me, writer.id())).isEqualTo(204);

        assertThat(statusOf(writer, post("/api/posts").contentType(MediaType.APPLICATION_JSON).content("""
                {"board": "FREE", "title": "follow-new-post 글", "content": "본문"}
                """))).isEqualTo(201);

        assertThat(jdbcTemplate.queryForObject("select count(*) from notification where recipient_id = ?",
                Long.class, me.id())).isZero();
    }
}
