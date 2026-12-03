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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 댓글 수(docs/16): 동시에 달아도 어긋나지 않고, 목록·정렬 응답에 반영된다. */
@SpringBootTest
@AutoConfigureMockMvc
class PostCommentCountIntegrationTest {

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

    private int comment(MockHttpSession session, long postId) throws Exception {
        return mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void 같은_글에_동시에_댓글_N개를_달면_댓글_수가_정확히_N_오른다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@comment-count.com");
        List<MockHttpSession> members = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            members.add(signUpAndLogin("member" + i + "@comment-count.com"));
        }
        long postId = createPost(writer);
        int perMember = 5;
        ExecutorService executor = Executors.newFixedThreadPool(members.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (MockHttpSession member : members) {
                for (int i = 0; i < perMember; i++) {
                    results.add(executor.submit(() -> {
                        start.await();
                        return comment(member, postId);
                    }));
                }
            }
            start.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get(20, TimeUnit.SECONDS)).isEqualTo(201);
            }
        } finally {
            executor.shutdownNow();
        }

        int total = members.size() * perMember;
        assertThat(jdbcTemplate.queryForObject("select comment_count from post where id = ?", Long.class, postId))
                .isEqualTo(total);
        assertThat(jdbcTemplate.queryForObject("select count(*) from comment where post_id = ?", Long.class, postId))
                .isEqualTo(total);
        mockMvc.perform(get("/api/posts/" + postId)).andExpect(jsonPath("$.commentCount").value(total));
    }

    @Test
    void 목록을_comments로_정렬하면_댓글_많은_글이_먼저다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@comment-sort.com");
        long quiet = createPost(writer);
        long busy = createPost(writer);
        comment(writer, busy);
        comment(writer, busy);
        comment(writer, quiet);

        // 다른 테스트가 남긴 글도 섞여 있으므로 두 글의 상대 순서만 본다
        String body = mockMvc.perform(get("/api/posts").param("sort", "comments").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id == %d)].commentCount".formatted(busy)).value(2))
                .andReturn().getResponse().getContentAsString();
        assertThat(body.indexOf("\"id\":" + busy + ",")).isNotNegative().isLessThan(body.indexOf("\"id\":" + quiet + ","));
    }
}
