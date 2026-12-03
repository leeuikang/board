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

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 글 고정과 글 삭제가 겹쳐도 500이 아니고, 지워진 글이 고정 공지에 남지 않는다(docs/24). */
@SpringBootTest
@AutoConfigureMockMvc
class PostPinConcurrencyIntegrationTest {

    private static final int ROUNDS = 20;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbcTemplate;

    private MockHttpSession signUpAndLogin(String email) throws Exception {
        mockMvc.perform(post("/api/members").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "회원"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    private int createPost(MockHttpSession session) throws Exception {
        String body = mockMvc.perform(post("/api/posts").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Integer.parseInt(body.replaceAll(".*\"id\":([0-9]+).*", "$1"));
    }

    @Test
    void 고정과_글_삭제가_겹쳐도_500이_아니고_지워진_글이_고정_공지에_남지_않는다() throws Exception {
        MockHttpSession admin = signUpAndLogin("admin@pin-race.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", "admin@pin-race.com");
        MockHttpSession writer = signUpAndLogin("writer@pin-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                int postId = createPost(writer);
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> pin = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(put("/api/admin/posts/" + postId + "/pin").session(admin))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/posts/" + postId).session(writer))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(deletion.get(10, TimeUnit.SECONDS)).as("round %d delete", round).isEqualTo(204);
                // 삭제보다 먼저면 204, 늦으면 404
                assertThat(pin.get(10, TimeUnit.SECONDS)).as("round %d pin", round).isIn(204, 404);
                assertGone(postId);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 해제와_글_삭제가_겹쳐도_500이_아니고_지워진_글이_고정_공지에_남지_않는다() throws Exception {
        MockHttpSession admin = signUpAndLogin("admin@unpin-race.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", "admin@unpin-race.com");
        MockHttpSession writer = signUpAndLogin("writer@unpin-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                int postId = createPost(writer);
                mockMvc.perform(put("/api/admin/posts/" + postId + "/pin").session(admin))
                        .andExpect(status().isNoContent());
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> unpin = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/admin/posts/" + postId + "/pin").session(admin))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/posts/" + postId).session(writer))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(deletion.get(10, TimeUnit.SECONDS)).as("round %d delete", round).isEqualTo(204);
                assertThat(unpin.get(10, TimeUnit.SECONDS)).as("round %d unpin", round).isIn(204, 404);
                assertGone(postId);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    /** 글 행이 없고, 고정 공지에도 나오지 않는다. */
    private void assertGone(int postId) throws Exception {
        assertThat(jdbcTemplate.queryForObject("select count(*) from post where id = ?", Integer.class, postId))
                .isZero();
        mockMvc.perform(get("/api/posts/notices").param("size", "10"))
                .andExpect(jsonPath("$[*].id", not(hasItem(postId))));
    }
}
