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

/** 스크랩(docs/18): 글 삭제·같은 회원의 동시 요청과 겹쳐도 500이 아니고 남는 데이터가 없다. */
@SpringBootTest
@AutoConfigureMockMvc
class BookmarkConcurrencyIntegrationTest {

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

    private long bookmarkRows(long postId) {
        return jdbcTemplate.queryForObject("select count(*) from bookmark where post_id = ?", Long.class, postId);
    }

    @Test
    void 스크랩과_동시에_글을_삭제해도_204이고_지워진_글의_스크랩이_남지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@bookmark-race.com");
        List<MockHttpSession> readers = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            readers.add(signUpAndLogin("reader" + i + "@bookmark-race.com"));
        }
        ExecutorService executor = Executors.newFixedThreadPool(readers.size() + 1);
        try {
            for (int round = 0; round < 20; round++) {
                long postId = createPost(writer);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> bookmarks = new ArrayList<>();
                for (MockHttpSession reader : readers) {
                    bookmarks.add(executor.submit(() -> {
                        start.await();
                        return mockMvc.perform(post("/api/posts/" + postId + "/bookmarks").session(reader))
                                .andReturn().getResponse().getStatus();
                    }));
                }
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/posts/" + postId).session(writer))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(deletion.get(10, TimeUnit.SECONDS)).as("round %d delete", round).isEqualTo(204);
                for (Future<Integer> bookmark : bookmarks) {
                    // 삭제보다 먼저 처리되면 204, 늦으면 404. 어느 쪽이든 500은 아니다.
                    assertThat(bookmark.get(10, TimeUnit.SECONDS)).as("round %d bookmark", round).isIn(204, 404);
                }
                assertThat(bookmarkRows(postId)).as("round %d rows", round).isZero();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 같은_회원이_동시에_여러_번_스크랩해도_한_번만_저장된다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@bookmark-dup.com");
        MockHttpSession reader = signUpAndLogin("reader@bookmark-dup.com");
        long postId = createPost(writer);
        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(post("/api/posts/" + postId + "/bookmarks").session(reader))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get(10, TimeUnit.SECONDS)).isEqualTo(204);
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(bookmarkRows(postId)).isEqualTo(1);
        mockMvc.perform(get("/api/members/me/bookmarks").session(reader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value((int) postId));
    }

    @Test
    void 스크랩한_회원이_탈퇴하면_스크랩이_지워진다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@bookmark-leave.com");
        MockHttpSession leaver = signUpAndLogin("leaver@bookmark-leave.com");
        long postId = createPost(writer);
        mockMvc.perform(post("/api/posts/" + postId + "/bookmarks").session(leaver)).andExpect(status().isNoContent());
        assertThat(bookmarkRows(postId)).isEqualTo(1);

        mockMvc.perform(delete("/api/members/me").session(leaver)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        assertThat(bookmarkRows(postId)).isZero();
    }
}
