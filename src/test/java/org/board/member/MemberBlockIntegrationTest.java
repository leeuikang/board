package org.board.member;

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

/** 회원 차단(docs/30): 세션 로그인으로 목록이 바뀌고, 동시 차단·탈퇴와 겹쳐도 500이 아니고 남는 데이터가 없다. */
@SpringBootTest
@AutoConfigureMockMvc
class MemberBlockIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private long signUp(String email) throws Exception {
        String body = mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "회원"}
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        return Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));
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

    private long blockRows(String where, long memberId) {
        return jdbcTemplate.queryForObject("select count(*) from member_block where " + where, Long.class, memberId);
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

    private int block(MockHttpSession session, long targetId) throws Exception {
        return mockMvc.perform(post("/api/members/" + targetId + "/block").session(session))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void 로그인하면_차단한_회원의_글이_목록에서_빠지고_댓글은_가려지며_로그인하지_않으면_그대로다() throws Exception {
        signUp("me@block-flow.com");
        long blockedId = signUp("bad@block-flow.com");
        MockHttpSession me = login("me@block-flow.com");
        MockHttpSession bad = login("bad@block-flow.com");
        String body = mockMvc.perform(post("/api/posts").session(bad)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "block-flow 글", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long postId = Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));
        mockMvc.perform(post("/api/posts/" + postId + "/comments").session(bad)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/members/" + blockedId + "/block").session(me)).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/posts").param("keyword", "block-flow").session(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/members/" + blockedId + "/posts").session(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.posts.totalElements").value(0));
        mockMvc.perform(get("/api/posts/" + postId).session(me)).andExpect(status().isOk()); // 상세는 막지 않는다
        mockMvc.perform(get("/api/posts/" + postId + "/comments").session(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].blocked").value(true))
                .andExpect(jsonPath("$.content[0].content").value("차단한 회원의 댓글입니다."));
        mockMvc.perform(get("/api/members/me/blocks").session(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].memberId").value((int) blockedId));

        mockMvc.perform(get("/api/posts").param("keyword", "block-flow"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get("/api/posts/" + postId + "/comments"))
                .andExpect(jsonPath("$.content[0].blocked").value(false));

        mockMvc.perform(delete("/api/members/" + blockedId + "/block").session(me)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/posts").param("keyword", "block-flow").session(me))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void 같은_회원이_동시에_여러_번_차단해도_한_번만_저장되고_204다() throws Exception {
        long meId = signUp("me@block-dup.com");
        long targetId = signUp("target@block-dup.com");
        MockHttpSession me = login("me@block-dup.com");

        List<Callable<Integer>> requests = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            requests.add(() -> block(me, targetId));
        }

        assertThat(concurrently(requests)).containsOnly(204);
        assertThat(blockRows("blocker_id = ?", meId)).isEqualTo(1);
    }

    @Test
    void 한도_가까이에서_동시에_차단해도_한도를_넘지_않고_넘친_요청은_409다() throws Exception {
        long meId = signUp("me@block-limit.com");
        List<Long> targets = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            targets.add(signUp("target" + i + "@block-limit.com"));
        }
        // blocked_id에는 FK가 없어(V19) 회원을 만들지 않고 998개를 채운다
        List<Object[]> rows = new ArrayList<>();
        for (long i = 1; i <= 998; i++) {
            rows.add(new Object[]{meId, 2_000_000L + i});
        }
        jdbcTemplate.batchUpdate("insert into member_block (created_at, updated_at, blocker_id, blocked_id) "
                + "values (current_timestamp, current_timestamp, ?, ?)", rows);
        MockHttpSession me = login("me@block-limit.com");

        List<Callable<Integer>> requests = new ArrayList<>();
        for (long targetId : targets) {
            requests.add(() -> block(me, targetId));
        }
        List<Integer> statuses = concurrently(requests);

        assertThat(statuses).containsOnly(204, 409);
        assertThat(statuses).filteredOn(s -> s == 204).hasSize(2);
        assertThat(blockRows("blocker_id = ?", meId)).isEqualTo(1_000);
    }

    @Test
    void 서로_동시에_차단해도_둘_다_204다() throws Exception {
        long aId = signUp("a@block-mutual.com");
        long bId = signUp("b@block-mutual.com");
        MockHttpSession a = login("a@block-mutual.com");
        MockHttpSession b = login("b@block-mutual.com");

        for (int round = 0; round < 10; round++) {
            assertThat(concurrently(List.of(() -> block(a, bId), () -> block(b, aId))))
                    .as("round %d", round).containsOnly(204);
            mockMvc.perform(delete("/api/members/" + bId + "/block").session(a)).andExpect(status().isNoContent());
            mockMvc.perform(delete("/api/members/" + aId + "/block").session(b)).andExpect(status().isNoContent());
        }
    }

    @Test
    void 탈퇴하면_그_회원이_한_차단과_그_회원을_대상으로_한_차단이_모두_지워진다() throws Exception {
        long leaverId = signUp("leaver@block-leave.com");
        long otherId = signUp("other@block-leave.com");
        long thirdId = signUp("third@block-leave.com");
        MockHttpSession leaver = login("leaver@block-leave.com");
        MockHttpSession other = login("other@block-leave.com");
        MockHttpSession third = login("third@block-leave.com");
        assertThat(block(leaver, otherId)).isEqualTo(204);
        assertThat(block(other, leaverId)).isEqualTo(204);
        assertThat(block(third, leaverId)).isEqualTo(204);
        assertThat(block(third, otherId)).isEqualTo(204);

        mockMvc.perform(delete("/api/members/me").session(leaver)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        assertThat(blockRows("blocker_id = ?", leaverId)).isZero();
        assertThat(blockRows("blocked_id = ?", leaverId)).isZero();
        assertThat(blockRows("blocker_id = ?", thirdId)).isEqualTo(1); // 탈퇴와 무관한 차단은 남는다
        mockMvc.perform(post("/api/members/" + leaverId + "/block").session(other))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("탈퇴한 회원입니다."));
    }
}
