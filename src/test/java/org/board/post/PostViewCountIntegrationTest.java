package org.board.post;

import org.board.member.MemberFixtures;
import org.board.post.service.ViewCountDeduplicator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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

/** 조회수(docs/14·31): 같은 사람의 중복 조회, 동시 조회·삭제와의 경합·updatedAt 불변, 그리고 likeCount가 실제 좋아요 수와 같은지. */
@SpringBootTest
@AutoConfigureMockMvc
class PostViewCountIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    ViewCountDeduplicator viewCountDeduplicator;

    private MockHttpSession signUpAndLogin(String email) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "회원"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        return login(email);
    }

    private MockHttpSession login(String email) throws Exception {
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    private long createPost(MockHttpSession session) throws Exception {
        String body = mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll(".*\"id\":([0-9]+).*", "$1"));
    }

    /** 비로그인 조회는 IP로 같은 사람을 가린다(docs/31). MockMvc의 기본 IP는 127.0.0.1이다. */
    private static RequestPostProcessor fromIp(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private long viewCountColumn(long postId) {
        return jdbcTemplate.queryForObject("select view_count from post where id = ?", Long.class, postId);
    }

    @Test
    void 같은_회원이_기간_안에_다시_보면_그대로이고_다른_회원은_따로_세며_작성자는_세지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@view-dedupe.com");
        MockHttpSession reader = signUpAndLogin("reader@view-dedupe.com");
        MockHttpSession other = signUpAndLogin("other@view-dedupe.com");
        long postId = createPost(writer);

        mockMvc.perform(get("/api/posts/" + postId).session(writer)).andExpect(jsonPath("$.viewCount").value(0));
        mockMvc.perform(get("/api/posts/" + postId).session(reader)).andExpect(jsonPath("$.viewCount").value(1));
        mockMvc.perform(get("/api/posts/" + postId).session(reader).with(fromIp("10.9.9.9")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.viewCount").value(1)); // 회원은 IP를 보지 않는다
        mockMvc.perform(get("/api/posts/" + postId).session(other)).andExpect(jsonPath("$.viewCount").value(2));
        assertThat(viewCountColumn(postId)).isEqualTo(2);
    }

    @Test
    void 비로그인은_IP로_같은_사람을_가린다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@view-ip.com");
        long postId = createPost(writer);

        mockMvc.perform(get("/api/posts/" + postId).with(fromIp("10.2.0.1"))).andExpect(jsonPath("$.viewCount").value(1));
        mockMvc.perform(get("/api/posts/" + postId).with(fromIp("10.2.0.1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.viewCount").value(1));
        mockMvc.perform(get("/api/posts/" + postId).with(fromIp("10.2.0.2"))).andExpect(jsonPath("$.viewCount").value(2));
    }

    @Test
    void 없는_글은_404이고_기록되지_않는다() throws Exception {
        MockHttpSession member = signUpAndLogin("reader@view-missing.com");
        long missingId = 987_654_321L;

        mockMvc.perform(get("/api/posts/" + missingId).with(fromIp("10.3.0.1"))).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/posts/" + missingId).session(member)).andExpect(status().isNotFound());

        // 기록이 남았다면 null이다. 확인하며 남긴 기록은 지워 다른 테스트에 남기지 않는다
        for (String viewer : List.of("ip:10.3.0.1", "m:reader@view-missing.com")) {
            Instant acquiredAt = viewCountDeduplicator.acquire(missingId, viewer);
            assertThat(acquiredAt).as(viewer).isNotNull();
            viewCountDeduplicator.release(missingId, viewer, acquiredAt);
        }
    }

    @Test
    void 같은_사람이_같은_글을_동시에_여러_번_봐도_한_번만_오른다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@view-same-race.com");
        long postId = createPost(writer);
        int threads = 16;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(get("/api/posts/" + postId).with(fromIp("10.4.0.1")))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get(15, TimeUnit.SECONDS)).isEqualTo(200);
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(viewCountColumn(postId)).isEqualTo(1);
    }

    private long likeCountColumn(long postId) {
        return jdbcTemplate.queryForObject("select like_count from post where id = ?", Long.class, postId);
    }

    private long likeRows(long postId) {
        return jdbcTemplate.queryForObject("select count(*) from post_like where post_id = ?", Long.class, postId);
    }

    @Test
    void 상세_조회하면_조회수가_1_오르고_응답에_오른_값이_담기며_updatedAt은_그대로다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@view-it.com");
        long postId = createPost(writer);
        Object updatedAtBefore = jdbcTemplate.queryForObject("select updated_at from post where id = ?",
                Object.class, postId);

        mockMvc.perform(get("/api/posts/" + postId).with(fromIp("10.0.0.1"))).andExpect(jsonPath("$.viewCount").value(1));
        mockMvc.perform(get("/api/posts/" + postId).with(fromIp("10.0.0.2"))).andExpect(jsonPath("$.viewCount").value(2));

        mockMvc.perform(get("/api/posts").param("size", "100"))
                .andExpect(jsonPath("$.content[?(@.id == %d)].viewCount".formatted(postId)).value(2));
        assertThat(jdbcTemplate.queryForObject("select updated_at from post where id = ?", Object.class, postId))
                .isEqualTo(updatedAtBefore);
    }

    @Test
    void 같은_글을_동시에_N번_조회하면_조회수가_정확히_N_오른다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@view-race.com");
        long postId = createPost(writer);
        int threads = 16;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int viewer = i; // 서로 다른 사람의 조회라 모두 센다(docs/31)
                results.add(executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(get("/api/posts/" + postId).with(fromIp("10.0.1." + viewer)))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get(15, TimeUnit.SECONDS)).isEqualTo(200);
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(jdbcTemplate.queryForObject("select view_count from post where id = ?", Long.class, postId))
                .isEqualTo(threads);
    }

    @Test
    void 글_삭제와_조회가_겹쳐도_500이_아니고_200_또는_404다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@view-delete.com");
        MockHttpSession reader1 = signUpAndLogin("reader1@view-delete.com");
        MockHttpSession reader2 = signUpAndLogin("reader2@view-delete.com");
        ExecutorService executor = Executors.newFixedThreadPool(5);
        try {
            for (int round = 0; round < 15; round++) {
                long postId = createPost(writer);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> views = new ArrayList<>();
                // 모두 다른 사람이라 올리는 경로로 겹친다: 비로그인 둘(incrementViewCount), 회원 둘(작성자 제외 갱신, docs/31)
                List<MockHttpServletRequestBuilder> requests = List.of(
                        get("/api/posts/" + postId).with(fromIp("10.5.0.1")),
                        get("/api/posts/" + postId).with(fromIp("10.5.0.2")),
                        get("/api/posts/" + postId).session(reader1),
                        get("/api/posts/" + postId).session(reader2));
                for (MockHttpServletRequestBuilder request : requests) {
                    views.add(executor.submit(() -> {
                        start.await();
                        return mockMvc.perform(request).andReturn().getResponse().getStatus();
                    }));
                }
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/posts/" + postId).session(writer))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(deletion.get(15, TimeUnit.SECONDS)).as("round %d delete", round).isEqualTo(204);
                for (Future<Integer> view : views) {
                    assertThat(view.get(15, TimeUnit.SECONDS)).as("round %d view", round).isIn(200, 404);
                }
                mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isNotFound());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 좋아요_취소_탈퇴_뒤_likeCount가_실제_좋아요_수와_같다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@like-count.com");
        MockHttpSession fan1 = signUpAndLogin("fan1@like-count.com");
        MockHttpSession fan2 = signUpAndLogin("fan2@like-count.com");
        MockHttpSession leaver = signUpAndLogin("leaver@like-count.com");
        long first = createPost(writer);
        long second = createPost(writer);

        for (MockHttpSession member : List.of(fan1, fan2, leaver)) {
            mockMvc.perform(post("/api/posts/" + first + "/likes").session(member)).andExpect(status().isNoContent());
        }
        mockMvc.perform(post("/api/posts/" + first + "/likes").session(fan1)).andExpect(status().isNoContent()); // 중복
        mockMvc.perform(post("/api/posts/" + second + "/likes").session(leaver)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/posts/" + first + "/likes").session(fan2)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/posts/" + first + "/likes").session(fan2)).andExpect(status().isNoContent()); // 중복 취소

        assertThat(likeCountColumn(first)).isEqualTo(2).isEqualTo(likeRows(first));
        assertThat(likeCountColumn(second)).isEqualTo(1).isEqualTo(likeRows(second));

        mockMvc.perform(delete("/api/members/me").session(leaver)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        assertThat(likeCountColumn(first)).isEqualTo(1).isEqualTo(likeRows(first));
        assertThat(likeCountColumn(second)).isZero().isEqualTo(likeRows(second));
    }

    @Test
    void 여러_회원이_동시에_좋아요하고_취소해도_likeCount가_좋아요_행_수와_같다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@like-race.com");
        long postId = createPost(writer);
        int members = 8;
        List<MockHttpSession> sessions = new ArrayList<>();
        for (int i = 0; i < members; i++) {
            sessions.add(signUpAndLogin("fan" + i + "@like-race.com"));
        }
        ExecutorService executor = Executors.newFixedThreadPool(members);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < members; i++) {
                MockHttpSession session = sessions.get(i);
                boolean cancel = i % 2 == 0; // 절반은 좋아요 뒤 곧바로 취소
                results.add(executor.submit(() -> {
                    start.await();
                    int liked = mockMvc.perform(post("/api/posts/" + postId + "/likes").session(session))
                            .andReturn().getResponse().getStatus();
                    if (!cancel) {
                        return liked;
                    }
                    int cancelled = mockMvc.perform(delete("/api/posts/" + postId + "/likes").session(session))
                            .andReturn().getResponse().getStatus();
                    return Math.max(liked, cancelled);
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get(15, TimeUnit.SECONDS)).isEqualTo(204);
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(likeRows(postId)).isEqualTo(members / 2);
        assertThat(likeCountColumn(postId)).isEqualTo(likeRows(postId));
    }
}
