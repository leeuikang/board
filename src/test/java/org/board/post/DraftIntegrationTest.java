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

/** 임시 저장(docs/35): 실패한 게시의 롤백, 탈퇴, 같은 회원의 동시 저장·게시. */
@SpringBootTest
@AutoConfigureMockMvc
class DraftIntegrationTest {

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

    private int saveDraft(MockHttpSession session, String board, String title) throws Exception {
        String body = mockMvc.perform(post("/api/drafts").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "%s", "title": "%s", "content": "본문"}
                                """.formatted(board, title)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Integer.parseInt(body.replaceAll(".*\"id\":([0-9]+).*", "$1"));
    }

    private long draftCount(String email) {
        return jdbcTemplate.queryForObject("""
                select count(*) from post_draft d join member m on m.id = d.member_id where m.email = ?
                """, Long.class, email);
    }

    private long postCount(String email) {
        return jdbcTemplate.queryForObject("""
                select count(*) from post p join member m on m.id = p.member_id where m.email = ?
                """, Long.class, email);
    }

    @Test
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(get("/api/drafts")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/drafts").contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"t\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/drafts/1/publish")).andExpect(status().isUnauthorized());
    }

    @Test
    void 게시하면_글이_생기고_임시_글은_404가_된다() throws Exception {
        MockHttpSession me = signUpAndLogin("flow@draft.com");
        int id = saveDraft(me, "FREE", "임시 제목");
        mockMvc.perform(get("/api/drafts").session(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("임시 제목"))
                .andExpect(jsonPath("$.content[0].content").doesNotExist());

        mockMvc.perform(post("/api/drafts/" + id + "/publish").session(me))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("임시 제목"))
                .andExpect(jsonPath("$.board.code").value("FREE"));

        mockMvc.perform(get("/api/drafts/" + id).session(me)).andExpect(status().isNotFound());
        assertThat(postCount("flow@draft.com")).isEqualTo(1);
    }

    @Test
    void 게시에_실패하면_임시_글이_그대로_남는다() throws Exception {
        MockHttpSession me = signUpAndLogin("fail@draft.com");
        int notice = saveDraft(me, "NOTICE", "공지인 척");
        int unknown = saveDraft(me, "NOPE", "없는 게시판");

        mockMvc.perform(post("/api/drafts/" + notice + "/publish").session(me)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/drafts/" + unknown + "/publish").session(me))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("board: 없는 게시판입니다."));

        mockMvc.perform(get("/api/drafts/" + notice).session(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("공지인 척"));
        assertThat(draftCount("fail@draft.com")).isEqualTo(2);
        assertThat(postCount("fail@draft.com")).isZero();
    }

    @Test
    void 탈퇴하면_임시_글이_지워진다() throws Exception {
        MockHttpSession me = signUpAndLogin("leave@draft.com");
        saveDraft(me, "FREE", "하나");
        saveDraft(me, "FREE", "둘");
        Long memberId = jdbcTemplate.queryForObject("select id from member where email = ?", Long.class,
                "leave@draft.com");

        mockMvc.perform(delete("/api/members/me").session(me).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        assertThat(jdbcTemplate.queryForObject("select count(*) from post_draft where member_id = ?", Long.class,
                memberId)).isZero();
    }

    @Test
    void 저장과_탈퇴가_겹쳐도_임시_글이_남지_않는다() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                String email = "race-leave" + round + "@draft.com";
                MockHttpSession me = signUpAndLogin(email);
                Long memberId = jdbcTemplate.queryForObject("select id from member where email = ?", Long.class,
                        email);
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> save = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(post("/api/drafts").session(me).contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"title\": \"탈퇴 직전\"}"))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> withdraw = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/members/me").session(me)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"password": "password1"}
                                            """))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(withdraw.get(10, TimeUnit.SECONDS)).as("round %d withdraw", round).isEqualTo(204);
                // 탈퇴보다 먼저면 201(탈퇴가 지움), 늦으면 회원을 찾지 못해 401
                assertThat(save.get(10, TimeUnit.SECONDS)).as("round %d save", round).isIn(201, 401);
                assertThat(jdbcTemplate.queryForObject("select count(*) from post_draft where member_id = ?",
                        Long.class, memberId)).as("round %d", round).isZero();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 같은_회원이_동시에_저장해도_한도를_넘지_않는다() throws Exception {
        MockHttpSession me = signUpAndLogin("race@draft.com");
        for (int i = 0; i < 15; i++) {
            saveDraft(me, "FREE", "미리" + i);
        }
        int threads = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(post("/api/drafts").session(me).contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"title\": \"동시\"}"))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get(10, TimeUnit.SECONDS));
            }
            assertThat(statuses).filteredOn(s -> s == 201).hasSize(5);
            assertThat(statuses).filteredOn(s -> s == 409).hasSize(5);
        } finally {
            executor.shutdownNow();
        }
        assertThat(draftCount("race@draft.com")).isEqualTo(20);
    }

    @Test
    void 같은_임시_글을_동시에_게시해도_글은_하나만_생긴다() throws Exception {
        MockHttpSession me = signUpAndLogin("double@draft.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 5; round++) {
                int id = saveDraft(me, "FREE", "두 번 누름" + round);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    results.add(executor.submit(() -> {
                        start.await();
                        return mockMvc.perform(post("/api/drafts/" + id + "/publish").session(me))
                                .andReturn().getResponse().getStatus();
                    }));
                }
                start.countDown();

                // 회원 잠금으로 차례로 처리되어 늦은 쪽은 지워진 임시 글이라 404다
                assertThat(List.of(results.get(0).get(10, TimeUnit.SECONDS), results.get(1).get(10, TimeUnit.SECONDS)))
                        .as("round %d", round).containsExactlyInAnyOrder(201, 404);
            }
        } finally {
            executor.shutdownNow();
        }
        assertThat(postCount("double@draft.com")).isEqualTo(5);
        assertThat(draftCount("double@draft.com")).isZero();
    }
}
