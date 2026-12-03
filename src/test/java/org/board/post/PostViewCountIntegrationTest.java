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

/** 조회수(docs/14): 동시 조회·삭제와의 경합·updatedAt 불변, 그리고 likeCount가 실제 좋아요 수와 같은지. */
@SpringBootTest
@AutoConfigureMockMvc
class PostViewCountIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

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

        mockMvc.perform(get("/api/posts/" + postId)).andExpect(jsonPath("$.viewCount").value(1));
        mockMvc.perform(get("/api/posts/" + postId)).andExpect(jsonPath("$.viewCount").value(2));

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
                results.add(executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(get("/api/posts/" + postId)).andReturn().getResponse().getStatus();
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
        ExecutorService executor = Executors.newFixedThreadPool(5);
        try {
            for (int round = 0; round < 15; round++) {
                long postId = createPost(writer);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> views = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    views.add(executor.submit(() -> {
                        start.await();
                        return mockMvc.perform(get("/api/posts/" + postId)).andReturn().getResponse().getStatus();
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
