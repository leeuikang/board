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

@SpringBootTest
@AutoConfigureMockMvc
class PostLikeIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private MockHttpSession signUpAndLogin(String email, String nickname) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "%s"}
                                """.formatted(email, nickname)))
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

    private long createPost(MockHttpSession session, String title) throws Exception {
        String body = mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "%s", "content": "본문"}
                                """.formatted(title)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll(".*\"id\":([0-9]+).*", "$1"));
    }

    @Test
    void 좋아요_중복_취소_삭제_전체_흐름() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@like.com", "작성자");
        MockHttpSession fan = signUpAndLogin("fan@like.com", "팬");
        long postId = createPost(writer, "인기글");

        mockMvc.perform(post("/api/posts/" + postId + "/likes").session(fan)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/posts/" + postId + "/likes").session(fan)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/posts/" + postId + "/likes").session(writer)).andExpect(status().isNoContent());

        // 비로그인도 likeCount를 볼 수 있고, 같은 회원의 중복 좋아요는 한 번만 센다
        mockMvc.perform(get("/api/posts/" + postId))
                .andExpect(jsonPath("$.likeCount").value(2));
        mockMvc.perform(get("/api/posts"))
                .andExpect(jsonPath("$.content[0].likeCount").value(2));
        mockMvc.perform(get("/api/members/me/posts").session(writer))
                .andExpect(jsonPath("$.content[0].likeCount").value(2));

        mockMvc.perform(delete("/api/posts/" + postId + "/likes").session(fan)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/posts/" + postId + "/likes").session(fan)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/posts/" + postId))
                .andExpect(jsonPath("$.likeCount").value(1));

        // 좋아요가 달린 글도 삭제된다
        mockMvc.perform(delete("/api/posts/" + postId).session(writer)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isNotFound());
    }

    @Test
    void 같은_회원이_동시에_좋아요해도_모두_204이고_한_번만_센다() throws Exception {
        MockHttpSession writer = signUpAndLogin("race-writer@like.com", "작성자");
        MockHttpSession fan = signUpAndLogin("race-fan@like.com", "팬");
        long postId = createPost(writer, "동시성");

        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(executor.submit(() -> {
                start.await();
                return mockMvc.perform(post("/api/posts/" + postId + "/likes").session(fan))
                        .andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        for (Future<Integer> result : results) {
            assertThat(result.get(10, TimeUnit.SECONDS)).isEqualTo(204);
        }
        executor.shutdown();

        mockMvc.perform(get("/api/posts/" + postId))
                .andExpect(jsonPath("$.likeCount").value(1));
    }

    @Test
    void 없는_글이면_404_비로그인이면_401이다() throws Exception {
        MockHttpSession me = signUpAndLogin("me@like.com", "나");

        mockMvc.perform(post("/api/posts/99999/likes").session(me)).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/posts/99999/likes").session(me)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/posts/1/likes")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/posts/1/likes")).andExpect(status().isUnauthorized());
    }

    @Test
    void 신고로_숨긴_글은_작성자와_관리자만_좋아요할_수_있고_취소는_된다() throws Exception {
        MockHttpSession writer = signUpAndLogin("hidden-writer@like.com", "작성자");
        MockHttpSession other = signUpAndLogin("hidden-other@like.com", "다른");
        MockHttpSession admin = signUpAndLogin("hidden-admin@like.com", "관리자");
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", "hidden-admin@like.com");
        long postId = createPost(writer, "숨길 글");
        mockMvc.perform(post("/api/posts/" + postId + "/likes").session(other)).andExpect(status().isNoContent());
        jdbcTemplate.update("update post set hidden_at = current_timestamp where id = ?", postId);

        mockMvc.perform(post("/api/posts/" + postId + "/likes").session(other)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/posts/" + postId + "/likes").session(writer)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/posts/" + postId + "/likes").session(admin)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/posts/" + postId + "/likes").session(other)).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/posts/" + postId)).andExpect(jsonPath("$.likeCount").value(2));
    }
}
