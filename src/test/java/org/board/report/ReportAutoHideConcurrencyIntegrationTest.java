package org.board.report;

import org.board.global.mail.RecordingMailer;
import org.board.member.MemberFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 같은 글·댓글에 기준 수(5)를 넘는 신고가 동시에 몰려도 글 잠금으로 차례로 세어 500이 없고,
 * 숨김은 한 번만 기록된다(docs/33).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(RecordingMailer.Config.class)
@ExtendWith(OutputCaptureExtension.class)
class ReportAutoHideConcurrencyIntegrationTest {

    private static final int REPORTERS = 8;
    private static final int ROUNDS = 5;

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

    private long create(MockHttpSession session, String url, String json) throws Exception {
        String body = mockMvc.perform(post(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll("^\\{\"id\":([0-9]+).*", "$1"));
    }

    @Test
    void 같은_글과_댓글에_신고가_동시에_몰려도_500이_아니고_숨김이_한_번만_기록된다(CapturedOutput output) throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@auto-hide-race.com");
        List<MockHttpSession> reporters = new ArrayList<>();
        for (int i = 0; i < REPORTERS; i++) {
            reporters.add(signUpAndLogin("reporter" + i + "@auto-hide-race.com"));
        }
        // 가입한 지 7일이 지난 회원의 신고만 센다
        jdbcTemplate.update("update member set created_at = dateadd('DAY', -8, current_timestamp) "
                + "where email like '%@auto-hide-race.com'");

        ExecutorService executor = Executors.newFixedThreadPool(REPORTERS);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                long postId = create(writer, "/api/posts", """
                        {"board": "FREE", "title": "제목", "content": "본문"}
                        """);
                long commentId = create(writer, "/api/posts/" + postId + "/comments", """
                        {"content": "댓글"}
                        """);

                List<Integer> statuses = reportAllAtOnce(executor, reporters, "/api/posts/" + postId + "/reports");
                statuses.addAll(reportAllAtOnce(executor, reporters, "/api/comments/" + commentId + "/reports"));

                assertThat(statuses).as("round %d", round).containsOnly(204);
                assertThat(jdbcTemplate.queryForObject("select hidden_at is not null from post where id = ?",
                        Boolean.class, postId)).as("round %d post hidden", round).isTrue();
                assertThat(jdbcTemplate.queryForObject("select hidden_at is not null from comment where id = ?",
                        Boolean.class, commentId)).as("round %d comment hidden", round).isTrue();
                assertThat(output.getOut().split("event=POST_AUTO_HIDDEN postId=" + postId + " ", -1))
                        .as("round %d post log", round).hasSize(2);
                assertThat(output.getOut().split("event=COMMENT_AUTO_HIDDEN commentId=" + commentId + " ", -1))
                        .as("round %d comment log", round).hasSize(2);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private List<Integer> reportAllAtOnce(ExecutorService executor, List<MockHttpSession> reporters, String url)
            throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        for (MockHttpSession reporter : reporters) {
            futures.add(executor.submit(() -> {
                start.await();
                return mockMvc.perform(post(url).session(reporter)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"reason": "SPAM"}
                                        """))
                        .andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> future : futures) {
            statuses.add(future.get(15, TimeUnit.SECONDS));
        }
        return statuses;
    }
}
