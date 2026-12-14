package org.board.post;

import org.board.member.MemberFixtures;
import org.board.comment.repository.CommentRepository;
import org.board.notification.repository.NotificationRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 글 삭제 도중 다른 요청이 좋아요·댓글을 추가해도 삭제가 실패하지 않아야 한다. */
@SpringBootTest
@AutoConfigureMockMvc
class PostDeleteConcurrencyIntegrationTest {

    private static final int ROUNDS = 20;
    private static final int MEMBERS = 3;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    CommentRepository commentRepository;

    @Autowired
    PostLikeRepository postLikeRepository;

    @Autowired
    NotificationRepository notificationRepository;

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

    @Test
    void 좋아요_댓글과_동시에_글을_삭제해도_204이고_남는_데이터가_없다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@delete-race.com");
        List<MockHttpSession> members = new ArrayList<>();
        for (int i = 0; i < MEMBERS; i++) {
            members.add(signUpAndLogin("member" + i + "@delete-race.com"));
        }
        // 댓글마다 다른 회원들을 멘션해, 멘션 알림(docs/38)도 지워진 글에 남지 않는지 본다
        String mentionIds = jdbcTemplate.queryForList("select id from member where email like 'member%@delete-race.com'",
                Long.class).toString();
        ExecutorService executor = Executors.newFixedThreadPool(MEMBERS * 2 + 1);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                long postId = createPost(writer);
                CountDownLatch start = new CountDownLatch(1);
                List<Callable<Integer>> tasks = new ArrayList<>();
                for (MockHttpSession member : members) {
                    tasks.add(() -> mockMvc.perform(post("/api/posts/" + postId + "/likes").session(member))
                            .andReturn().getResponse().getStatus());
                    tasks.add(() -> mockMvc.perform(post("/api/posts/" + postId + "/comments").session(member)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"content": "댓글", "mentionIds": %s}
                                            """.formatted(mentionIds)))
                            .andReturn().getResponse().getStatus());
                }
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/posts/" + postId).session(writer))
                            .andReturn().getResponse().getStatus();
                });
                List<Future<Integer>> others = new ArrayList<>();
                for (Callable<Integer> task : tasks) {
                    others.add(executor.submit(() -> {
                        start.await();
                        return task.call();
                    }));
                }
                start.countDown();

                assertThat(deletion.get(10, TimeUnit.SECONDS)).as("round %d delete", round).isEqualTo(204);
                for (Future<Integer> other : others) {
                    // 삭제보다 먼저 처리되면 성공, 늦으면 404. 어느 쪽이든 500은 아니다.
                    assertThat(other.get(10, TimeUnit.SECONDS)).as("round %d like/comment", round).isIn(201, 204, 404);
                }
                mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isNotFound());
                assertThat(commentRepository.findAll()).noneMatch(c -> c.getPost().getId().equals(postId));
                assertThat(postLikeRepository.findAll()).noneMatch(l -> l.getPost().getId().equals(postId));
                // 댓글과 같은 트랜잭션에서 만든 알림도 남지 않는다(docs/22)
                assertThat(notificationRepository.findAll()).noneMatch(n -> n.getPost().getId().equals(postId));
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private long createComment(MockHttpSession session, long postId) throws Exception {
        String body = mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll("^\\{\"id\":([0-9]+).*", "$1"));
    }

    @Test
    void 글_삭제와_동시에_글_수정_댓글_수정_삭제가_와도_500이_아니다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@edit-race.com");
        MockHttpSession commenter = signUpAndLogin("commenter@edit-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                long postId = createPost(writer);
                long editedComment = createComment(commenter, postId);
                long deletedComment = createComment(commenter, postId);
                CountDownLatch start = new CountDownLatch(1);
                List<Callable<Integer>> tasks = List.of(
                        () -> mockMvc.perform(put("/api/posts/" + postId).session(writer)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"board": "FREE", "title": "수정", "content": "수정"}
                                                """))
                                .andReturn().getResponse().getStatus(),
                        () -> mockMvc.perform(put("/api/comments/" + editedComment).session(commenter)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"content": "수정"}
                                                """))
                                .andReturn().getResponse().getStatus(),
                        () -> mockMvc.perform(delete("/api/comments/" + deletedComment).session(commenter))
                                .andReturn().getResponse().getStatus());
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/posts/" + postId).session(writer))
                            .andReturn().getResponse().getStatus();
                });
                List<Future<Integer>> others = new ArrayList<>();
                for (Callable<Integer> task : tasks) {
                    others.add(executor.submit(() -> {
                        start.await();
                        return task.call();
                    }));
                }
                start.countDown();

                assertThat(deletion.get(10, TimeUnit.SECONDS)).as("round %d delete", round).isEqualTo(204);
                for (Future<Integer> other : others) {
                    // 삭제보다 먼저 처리되면 성공(200·204), 늦으면 이미 삭제되어 404
                    assertThat(other.get(10, TimeUnit.SECONDS)).as("round %d edit", round).isIn(200, 204, 404);
                }
                mockMvc.perform(get("/api/posts/" + postId)).andExpect(status().isNotFound());
                assertThat(commentRepository.findAll()).noneMatch(c -> c.getPost().getId().equals(postId));
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 부모_댓글_삭제와_동시에_답글을_달아도_500이_아니고_부모_없는_답글이_남지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@reply-race.com");
        MockHttpSession replier = signUpAndLogin("replier@reply-race.com");
        long postId = createPost(writer);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                long parentId = createComment(writer, postId);
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> reply = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(post("/api/posts/" + postId + "/comments").session(replier)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"content": "답글", "parentId": %d}
                                            """.formatted(parentId)))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/comments/" + parentId).session(writer))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(deletion.get(10, TimeUnit.SECONDS)).as("round %d delete", round).isEqualTo(204);
                int replyStatus = reply.get(10, TimeUnit.SECONDS);
                var parent = commentRepository.findById(parentId);
                if (replyStatus == 201) {
                    // 답글이 먼저: 부모는 지워지지 않고 삭제 표시로 남는다
                    assertThat(parent).as("round %d parent", round).hasValueSatisfying(p -> assertThat(p.isDeleted()).isTrue());
                } else {
                    // 삭제가 먼저: 부모가 없어 404이고 답글도 남지 않는다
                    assertThat(replyStatus).as("round %d reply", round).isEqualTo(404);
                    assertThat(parent).as("round %d parent", round).isEmpty();
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
