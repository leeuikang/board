package org.board.member;

import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.post.repository.PostLikeRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 탈퇴가 (좋아요한) 글의 삭제·같은 글의 다른 좋아요와 겹쳐도 500 없이 끝나고 데이터가 남지 않아야 한다. */
@SpringBootTest
@AutoConfigureMockMvc
class MemberWithdrawConcurrencyIntegrationTest {

    private static final int ROUNDS = 15;
    private static final int POSTS_PER_ROUND = 4;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    PostLikeRepository postLikeRepository;

    @Autowired
    MemberRepository memberRepository;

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

    @Test
    void 탈퇴와_글_삭제_다른_회원의_좋아요가_동시에_와도_500이_아니고_탈퇴한_회원의_좋아요는_남지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@withdraw-race.com");
        MockHttpSession bystander = signUpAndLogin("bystander@withdraw-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(POSTS_PER_ROUND + 3);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                MockHttpSession leaver = signUpAndLogin("leaver" + round + "@withdraw-race.com");
                List<Long> postIds = new ArrayList<>();
                for (int i = 0; i < POSTS_PER_ROUND; i++) {
                    long postId = createPost(writer);
                    postIds.add(postId);
                    mockMvc.perform(post("/api/posts/" + postId + "/likes").session(leaver))
                            .andExpect(status().is2xxSuccessful());
                }
                String me = mockMvc.perform(get("/api/members/me").session(leaver))
                        .andReturn().getResponse().getContentAsString();
                long leaverId = Long.parseLong(me.replaceAll(".*\"id\":([0-9]+).*", "$1"));
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                results.add(executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/members/me").session(leaver)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"password": "password1"}
                                            """))
                            .andReturn().getResponse().getStatus();
                }));
                // 탈퇴자가 좋아요한 글을 거꾸로도 지워 잠금 순서가 엇갈리게 한다
                for (int i = postIds.size() - 1; i >= 0; i -= 2) {
                    long postId = postIds.get(i);
                    results.add(executor.submit(() -> {
                        start.await();
                        return mockMvc.perform(delete("/api/posts/" + postId).session(writer))
                                .andReturn().getResponse().getStatus();
                    }));
                }
                long likedByBystander = postIds.get(0);
                results.add(executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(post("/api/posts/" + likedByBystander + "/likes").session(bystander))
                            .andReturn().getResponse().getStatus();
                }));
                start.countDown();

                assertThat(results.get(0).get(15, TimeUnit.SECONDS)).as("round %d withdraw", round).isEqualTo(204);
                for (Future<Integer> result : results.subList(1, results.size())) {
                    // 글 삭제는 204, 이미 지워진 글에는 404, 좋아요는 2xx 또는 404. 500은 없다.
                    assertThat(result.get(15, TimeUnit.SECONDS)).as("round %d other", round).isIn(204, 404);
                }
                assertThat(postLikeRepository.findPostIdsByMemberId(leaverId))
                        .as("round %d likes of the withdrawn member", round).isEmpty();
                mockMvc.perform(get("/api/members/me").session(leaver)).andExpect(status().isUnauthorized());
                assertLikeCountsMatchLikeRows(round);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 탈퇴와_닉네임_비밀번호_변경이_동시에_와도_탈퇴가_되돌려지지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@withdraw-edit-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                String email = "leaver" + round + "@withdraw-edit-race.com";
                MockHttpSession leaver = signUpAndLogin(email);
                // 좋아요한 글이 있으면 탈퇴가 글 잠금을 기다리는 동안 다른 변경이 끼어들 틈이 넓어진다
                for (int i = 0; i < POSTS_PER_ROUND; i++) {
                    mockMvc.perform(post("/api/posts/" + createPost(writer) + "/likes").session(leaver))
                            .andExpect(status().is2xxSuccessful());
                }
                String me = mockMvc.perform(get("/api/members/me").session(leaver))
                        .andReturn().getResponse().getContentAsString();
                long leaverId = Long.parseLong(me.replaceAll(".*\"id\":([0-9]+).*", "$1"));
                // 기기마다 세션이 따로 있다. 한 MockHttpSession을 여러 스레드가 함께 쓰면, 한 요청이 세션을 무효화하는 동안
                // 다른 요청의 MockMvc가 그 세션을 읽다가 IllegalStateException이 난다(실제 서버에서는 생기지 않는 테스트 쪽 오류).
                MockHttpSession renameDevice = login(email);
                MockHttpSession passwordDevice = login(email);
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> withdrawal = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/members/me").session(leaver)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"password": "password1"}
                                            """))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> rename = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(patch("/api/members/me").session(renameDevice)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"nickname": "새닉"}
                                            """))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> passwordChange = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(put("/api/members/me/password").session(passwordDevice)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"currentPassword": "password1", "newPassword": "newpassword2"}
                                            """))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                // 비밀번호 변경이 먼저 끝나면 탈퇴의 비밀번호 확인이 틀려 400이 된다. 이때는 탈퇴하지 않은 상태로 남는다.
                // 비밀번호 변경이 세션을 끊은 뒤 도착한 탈퇴는 401이 된다. 이때도 탈퇴하지 않은 상태로 남는다.
                int withdrawStatus = withdrawal.get(15, TimeUnit.SECONDS);
                int passwordStatus = passwordChange.get(15, TimeUnit.SECONDS);
                assertThat(withdrawStatus).as("round %d withdraw", round).isIn(204, 400, 401);
                assertThat(rename.get(15, TimeUnit.SECONDS)).as("round %d rename", round).isIn(200, 401);
                assertThat(passwordStatus).as("round %d password", round).isIn(204, 401);
                // 회원 잠금으로 차례로 처리되므로 탈퇴와 비밀번호 변경이 둘 다 성공할 수는 없다
                assertThat(withdrawStatus == 204 && passwordStatus == 204).as("round %d both succeeded", round).isFalse();

                Member stored = memberRepository.findById(leaverId).orElseThrow();
                if (withdrawStatus == 204) {
                    assertThat(stored.isWithdrawn()).as("round %d still withdrawn", round).isTrue();
                    assertThat(stored.getEmail()).isNotEqualTo(email);
                    assertThat(stored.getNickname()).isEqualTo("탈퇴한 회원");
                    loginFails(email, "password1");
                    loginFails(email, "newpassword2");
                } else {
                    assertThat(stored.isWithdrawn()).as("round %d not withdrawn", round).isFalse();
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 탈퇴와_같은_회원의_좋아요_글_댓글_작성이_겹쳐도_탈퇴한_회원의_데이터가_새로_남지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@withdraw-write-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                MockHttpSession leaver = signUpAndLogin("leaver" + round + "@withdraw-write-race.com");
                // 좋아요한 글이 있으면 탈퇴가 글 잠금을 기다리는 동안 다른 요청이 끼어들 틈이 넓어진다
                for (int i = 0; i < POSTS_PER_ROUND; i++) {
                    mockMvc.perform(post("/api/posts/" + createPost(writer) + "/likes").session(leaver))
                            .andExpect(status().is2xxSuccessful());
                }
                long target = createPost(writer);
                String me = mockMvc.perform(get("/api/members/me").session(leaver))
                        .andReturn().getResponse().getContentAsString();
                long leaverId = Long.parseLong(me.replaceAll(".*\"id\":([0-9]+).*", "$1"));
                // 기기마다 세션이 따로 있다. 한 MockHttpSession을 여러 스레드가 함께 쓰면 MockMvc 쪽에서 오류가 난다.
                String email = "leaver" + round + "@withdraw-write-race.com";
                MockHttpSession likeDevice = login(email);
                MockHttpSession postDevice = login(email);
                MockHttpSession commentDevice = login(email);
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> withdrawal = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/members/me").session(leaver)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"password": "password1"}
                                            """))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> like = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(post("/api/posts/" + target + "/likes").session(likeDevice))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> newPost = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(post("/api/posts").session(postDevice)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"board": "FREE", "title": "제목", "content": "본문"}
                                            """))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> newComment = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(post("/api/posts/" + target + "/comments").session(commentDevice)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"content": "댓글"}
                                            """))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(withdrawal.get(15, TimeUnit.SECONDS)).as("round %d withdraw", round).isEqualTo(204);
                // 탈퇴보다 먼저 처리되면 성공, 탈퇴가 끝난 뒤면 회원을 찾지 못해 401. 500은 없다.
                assertThat(like.get(15, TimeUnit.SECONDS)).as("round %d like", round).isIn(204, 401);
                assertThat(newPost.get(15, TimeUnit.SECONDS)).as("round %d post", round).isIn(201, 401);
                assertThat(newComment.get(15, TimeUnit.SECONDS)).as("round %d comment", round).isIn(201, 401);

                assertThat(postLikeRepository.findPostIdsByMemberId(leaverId))
                        .as("round %d likes of the withdrawn member", round).isEmpty();
                // 탈퇴 전에 만든 글·댓글은 남는 것이 정상이다. 탈퇴 뒤에 만들어진 것은 없어야 한다.
                assertThat(jdbcTemplate.queryForObject("""
                        select (select count(*) from post p where p.member_id = m.id and p.created_at > m.withdrawn_at)
                             + (select count(*) from comment c where c.member_id = m.id and c.created_at > m.withdrawn_at)
                        from member m where m.id = ?
                        """, Long.class, leaverId)).as("round %d rows created after withdrawal", round).isZero();
                assertLikeCountsMatchLikeRows(round);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    /** 탈퇴·글 삭제·좋아요가 겹쳐도 글의 likeCount가 실제 좋아요 행 수와 어긋나지 않아야 한다(docs/14). */
    private void assertLikeCountsMatchLikeRows(int round) {
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from post p
                where p.like_count <> (select count(*) from post_like l where l.post_id = p.id)
                """, Long.class)).as("round %d posts whose like_count differs from the like rows", round).isZero();
    }

    private void loginFails(String email, String password) throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "%s"}
                                """.formatted(email, password)))
                .andExpect(status().isUnauthorized());
    }
}
