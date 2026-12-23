package org.board.attachment;

import org.board.member.MemberFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 회원마다 붙지 않은 파일 수 한도(docs/43). 한도를 3으로 낮춰 확인한다. */
@SpringBootTest(properties = "board.attachment.max-unattached=3")
@AutoConfigureMockMvc
class AttachmentUnattachedLimitIntegrationTest {

    private static final String LIMIT_MESSAGE = "글에 붙지 않은 파일이 너무 많습니다. 올린 파일을 글에 붙이거나 지운 뒤 다시 올려 주세요.";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Value("${board.attachment.dir}")
    String dir;

    private MockHttpSession signUpAndLogin(String email, boolean admin) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "회원"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        if (admin) {
            jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", email);
        }
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    private ResultActions upload(MockHttpSession session) throws Exception {
        return mockMvc.perform(multipart("/api/attachments")
                .file(new MockMultipartFile("file", "cat.png", "image/png", AttachmentIntegrationTest.PNG))
                .session(session));
    }

    private long uploadPng(MockHttpSession session) throws Exception {
        return idOf(upload(session).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private long createPost(MockHttpSession session, String attachmentIdsJson) throws Exception {
        return idOf(mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문", "attachmentIds": %s}
                                """.formatted(attachmentIdsJson)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private static long idOf(String body) {
        return Long.parseLong(body.replaceAll(".*?\"id\":([0-9]+).*", "$1"));
    }

    private long uploadedRows(String email) {
        return jdbcTemplate.queryForObject("select count(*) from attachment a join member m on a.uploader_id = m.id "
                + "where m.email = ?", Long.class, email);
    }

    private long filesOnDisk() throws IOException {
        try (Stream<Path> files = Files.list(Path.of(dir))) {
            return files.count();
        }
    }

    private void assertLimitExceeded(MockHttpSession session) throws Exception {
        upload(session).andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value(LIMIT_MESSAGE));
    }

    @Test
    void 붙지_않은_파일이_한도만큼_있으면_409이고_하나를_글에_붙이면_다시_올릴_수_있다() throws Exception {
        String email = "full@unattached.com";
        MockHttpSession member = signUpAndLogin(email, false);
        long first = uploadPng(member);
        uploadPng(member);
        uploadPng(member);
        long files = filesOnDisk();

        assertLimitExceeded(member);
        assertThat(uploadedRows(email)).isEqualTo(3);
        assertThat(filesOnDisk()).as("거절된 올리기는 디스크에 파일을 남기지 않는다").isEqualTo(files);

        createPost(member, "[" + first + "]");
        uploadPng(member);
        assertLimitExceeded(member);
    }

    @Test
    void 한도에_닿은_뒤_하나를_지우면_다시_올릴_수_있다() throws Exception {
        MockHttpSession member = signUpAndLogin("delete@unattached.com", false);
        long first = uploadPng(member);
        uploadPng(member);
        uploadPng(member);
        assertLimitExceeded(member);

        mockMvc.perform(delete("/api/attachments/" + first).session(member)).andExpect(status().isNoContent());

        uploadPng(member);
        assertLimitExceeded(member);
    }

    @Test
    void 다른_회원의_파일은_세지_않는다() throws Exception {
        MockHttpSession full = signUpAndLogin("a@unattached-other.com", false);
        for (int i = 0; i < 3; i++) {
            uploadPng(full);
        }
        assertLimitExceeded(full);

        uploadPng(signUpAndLogin("b@unattached-other.com", false));
    }

    @Test
    void 글을_지우거나_수정에서_빼서_떼어진_파일도_센다() throws Exception {
        MockHttpSession member = signUpAndLogin("detached@unattached.com", false);
        long a = uploadPng(member);
        long b = uploadPng(member);
        long c = uploadPng(member);
        long deleted = createPost(member, "[" + a + ", " + b + "]");
        long edited = createPost(member, "[" + c + "]");

        mockMvc.perform(delete("/api/posts/" + deleted).session(member)).andExpect(status().isNoContent());
        mockMvc.perform(put("/api/posts/" + edited).session(member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "제목", "content": "본문", "attachmentIds": []}
                                """))
                .andExpect(status().isOk());

        assertLimitExceeded(member);
    }

    @Test
    void 관리자는_한도가_없다() throws Exception {
        MockHttpSession admin = signUpAndLogin("admin@unattached.com", true);
        for (int i = 0; i < 4; i++) {
            uploadPng(admin);
        }
    }

    @Test
    void 한도_직전에_동시에_올려도_한도까지만_저장된다() throws Exception {
        String email = "race@unattached.com";
        MockHttpSession member = signUpAndLogin(email, false);
        uploadPng(member);
        uploadPng(member);
        long files = filesOnDisk();

        int threads = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return upload(member).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get(10, TimeUnit.SECONDS));
            }

            assertThat(statuses).containsOnly(201, 409);
            assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
            assertThat(uploadedRows(email)).isEqualTo(3);
            assertThat(filesOnDisk()).isEqualTo(files + 1);
        } finally {
            executor.shutdownNow();
        }
    }
}
