package org.board.board;

import org.board.board.repository.BoardRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 게시판 삭제와 그 게시판의 글 작성이 겹쳐도 500이 아니고, 지워진 게시판의 글이 남지 않는다(docs/23). */
@SpringBootTest
@AutoConfigureMockMvc
class BoardDeleteConcurrencyIntegrationTest {

    private static final int ROUNDS = 20;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    BoardRepository boardRepository;

    /** 관리자로 만든다. 글 작성자도 관리자라 작성 한도(20)에 걸리지 않는다. */
    private MockHttpSession adminSession(String email) throws Exception {
        mockMvc.perform(post("/api/members").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "관리자"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", email);
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    @Test
    void 게시판_삭제와_글_작성이_겹쳐도_500이_아니고_결과가_어긋나지_않는다() throws Exception {
        MockHttpSession admin = adminSession("admin@board-race.com");
        MockHttpSession writer = adminSession("writer@board-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                String code = "RACE" + round;
                mockMvc.perform(post("/api/admin/boards").session(admin).contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"code": "%s", "name": "경합"}
                                        """.formatted(code)))
                        .andExpect(status().isCreated());
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> creation = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(post("/api/posts").session(writer).contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"board": "%s", "title": "제목", "content": "본문"}
                                            """.formatted(code)))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/admin/boards/" + code).session(admin))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                int created = creation.get(10, TimeUnit.SECONDS);
                int deleted = deletion.get(10, TimeUnit.SECONDS);
                // 작성이 먼저면 201 + 삭제 409(게시판 남음), 삭제가 먼저면 204 + 작성 400(없는 게시판)
                if (created == 201) {
                    assertThat(deleted).as("round %d delete", round).isEqualTo(409);
                    assertThat(boardRepository.findByCode(code)).isPresent();
                } else {
                    assertThat(created).as("round %d create", round).isEqualTo(400);
                    assertThat(deleted).as("round %d delete", round).isEqualTo(204);
                    assertThat(boardRepository.findByCode(code)).isEmpty();
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
