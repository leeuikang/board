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
import org.springframework.test.web.servlet.ResultActions;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 글 수정 이력(docs/36): 보는 사람, 탈퇴·삭제, 동시 수정. */
@SpringBootTest
@AutoConfigureMockMvc
class PostRevisionIntegrationTest {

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

    private MockHttpSession signUpAdmin(String email) throws Exception {
        MockHttpSession session = signUpAndLogin(email);
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", email);
        return session;
    }

    private long createPost(MockHttpSession session) throws Exception {
        String body = mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll(".*?\"id\":([0-9]+).*", "$1"));
    }

    private ResultActions edit(MockHttpSession session, long postId, String title) throws Exception {
        return mockMvc.perform(put("/api/posts/" + postId).session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title": "%s", "content": "본문"}
                        """.formatted(title)));
    }

    private long revisionsOf(long postId) {
        return jdbcTemplate.queryForObject("select count(*) from post_revision where post_id = ?", Long.class, postId);
    }

    @Test
    void 작성자와_관리자는_이력을_보고_다른_회원은_403_로그인하지_않으면_401_없는_글은_404다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@revision-view.com");
        MockHttpSession other = signUpAndLogin("other@revision-view.com");
        MockHttpSession admin = signUpAdmin("admin@revision-view.com");
        long postId = createPost(writer);
        edit(writer, postId, "두 번째").andExpect(status().isOk());
        edit(writer, postId, "세 번째").andExpect(status().isOk());

        mockMvc.perform(get("/api/posts/" + postId + "/revisions").session(writer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].title").value("두 번째"))
                .andExpect(jsonPath("$.content[1].title").value("제목"))
                .andExpect(jsonPath("$.content[0].editedAt").exists());
        mockMvc.perform(get("/api/posts/" + postId + "/revisions").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get("/api/posts/" + postId + "/revisions").session(other))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/posts/" + postId + "/revisions"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/posts/999999/revisions").session(writer))
                .andExpect(status().isNotFound());
        // 글 상세는 그대로 공개다
        mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isOk());
    }

    @Test
    void 숨긴_글도_작성자와_관리자만_이력을_본다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@revision-hidden.com");
        MockHttpSession other = signUpAndLogin("other@revision-hidden.com");
        MockHttpSession admin = signUpAdmin("admin@revision-hidden.com");
        long postId = createPost(writer);
        edit(writer, postId, "고친 제목").andExpect(status().isOk());
        jdbcTemplate.update("update post set hidden_at = current_timestamp where id = ?", postId);

        mockMvc.perform(get("/api/posts/" + postId + "/revisions").session(writer)).andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/" + postId + "/revisions").session(admin)).andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/" + postId + "/revisions").session(other)).andExpect(status().isForbidden());
    }

    @Test
    void 작성자가_탈퇴해도_이력은_남아_관리자가_보고_글을_지우면_함께_지워진다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@revision-withdraw.com");
        MockHttpSession admin = signUpAdmin("admin@revision-withdraw.com");
        long postId = createPost(writer);
        edit(writer, postId, "고친 제목").andExpect(status().isOk());

        mockMvc.perform(delete("/api/members/me").session(writer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/posts/" + postId + "/revisions").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("제목"));

        mockMvc.perform(delete("/api/posts/" + postId).session(admin)).andExpect(status().isNoContent());
        assertThat(revisionsOf(postId)).isZero();
    }

    @Test
    void 같은_글을_동시에_고쳐도_이력이_빠지거나_섞이지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@revision-race.com");
        long postId = createPost(writer);
        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Integer> statuses = new ArrayList<>();
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String title = "제목" + i;
                results.add(executor.submit(() -> {
                    start.await();
                    return edit(writer, postId, title).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                statuses.add(result.get(10, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(statuses).containsOnly(200);
        // 수정마다 바로 앞 내용이 한 행씩 남으므로, 이력 제목들과 지금 제목을 합치면 원래 제목과 고친 제목이 하나씩이다
        List<String> titles = new ArrayList<>(jdbcTemplate.queryForList(
                "select title from post_revision where post_id = ? order by id", String.class, postId));
        assertThat(titles).hasSize(threads).first().isEqualTo("제목");
        titles.add(jdbcTemplate.queryForObject("select title from post where id = ?", String.class, postId));
        List<String> expected = new ArrayList<>(List.of("제목"));
        for (int i = 0; i < threads; i++) {
            expected.add("제목" + i);
        }
        assertThat(titles).containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void 글_삭제와_수정이_겹쳐도_500이_나지_않고_이력이_남지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@revision-delete-race.com");
        for (int round = 0; round < 5; round++) {
            long postId = createPost(writer);
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> edited = executor.submit(() -> {
                    start.await();
                    return edit(writer, postId, "고친 제목").andReturn().getResponse().getStatus();
                });
                Future<Integer> deleted = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/posts/" + postId).session(writer))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();
                assertThat(edited.get(10, TimeUnit.SECONDS)).isIn(200, 404);
                assertThat(deleted.get(10, TimeUnit.SECONDS)).isEqualTo(204);
            } finally {
                executor.shutdownNow();
            }
            assertThat(revisionsOf(postId)).isZero();
        }
    }
}
