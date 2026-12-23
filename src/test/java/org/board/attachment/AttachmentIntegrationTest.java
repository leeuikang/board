package org.board.attachment;

import org.board.attachment.service.AttachmentService;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 이미지 첨부(docs/42): 올리기·붙이기·받기·지우기(docs/52)·고아 파일 정리. 올리기 한도(429)는 WriteRateLimitIntegrationTest에서 본다. */
@SpringBootTest
@AutoConfigureMockMvc
class AttachmentIntegrationTest {

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'};

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    AttachmentService attachmentService;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Value("${board.attachment.dir}")
    String dir;

    private MockHttpSession signUpAndLogin(String email, boolean verified) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "회원"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        if (verified) {
            MemberFixtures.verifyEmail(jdbcTemplate, email);
        }
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    private MockHttpSession signUpAndLogin(String email) throws Exception {
        return signUpAndLogin(email, true);
    }

    private ResultActions upload(MockHttpSession session, String name, String contentType, byte[] bytes) throws Exception {
        return mockMvc.perform(multipart("/api/attachments")
                .file(new MockMultipartFile("file", name, contentType, bytes)).session(session));
    }

    private long uploadPng(MockHttpSession session) throws Exception {
        return idOf(upload(session, "cat.png", "image/png", PNG).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private ResultActions writePost(MockHttpSession session, Long... attachmentIds) throws Exception {
        return mockMvc.perform(post("/api/posts").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"board": "FREE", "title": "제목", "content": "본문", "attachmentIds": %s}
                        """.formatted(json(attachmentIds))));
    }

    private long createPost(MockHttpSession session, Long... attachmentIds) throws Exception {
        return idOf(writePost(session, attachmentIds).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private ResultActions editPost(MockHttpSession session, long postId, String attachmentIdsJson) throws Exception {
        String attachments = attachmentIdsJson == null ? "" : ", \"attachmentIds\": " + attachmentIdsJson;
        return mockMvc.perform(put("/api/posts/" + postId).session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\": \"제목\", \"content\": \"본문\"" + attachments + "}"));
    }

    private static String json(Long... ids) {
        return Arrays.stream(ids).map(String::valueOf).collect(Collectors.joining(", ", "[", "]"));
    }

    private static long idOf(String body) {
        return Long.parseLong(body.replaceAll(".*?\"id\":([0-9]+).*", "$1"));
    }

    private Long postIdOf(long attachmentId) {
        return jdbcTemplate.queryForObject("select post_id from attachment where id = ?", Long.class, attachmentId);
    }

    private Path storedFile(long attachmentId) {
        String name = jdbcTemplate.queryForObject("select stored_name from attachment where id = ?", String.class,
                attachmentId);
        return Path.of(dir).resolve(name);
    }

    private long attachmentRows(long attachmentId) {
        return jdbcTemplate.queryForObject("select count(*) from attachment where id = ?", Long.class, attachmentId);
    }

    @Test
    void 올린_이미지를_글에_붙이면_상세에_나오고_누구나_받을_수_있다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-flow.com");
        long first = uploadPng(writer);
        long second = uploadPng(writer);

        long postId = createPost(writer, second, first);

        mockMvc.perform(get("/api/posts/" + postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments.length()").value(2))
                .andExpect(jsonPath("$.attachments[0].id").value(first)) // 올린 순
                .andExpect(jsonPath("$.attachments[1].id").value(second))
                .andExpect(jsonPath("$.attachments[0].originalName").value("cat.png"))
                .andExpect(jsonPath("$.attachments[0].contentType").value("image/png"))
                .andExpect(jsonPath("$.attachments[0].size").value(PNG.length))
                .andExpect(jsonPath("$.attachments[0].url").value("/api/attachments/" + first));
        mockMvc.perform(get("/api/attachments/" + first))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; sandbox"))
                .andExpect(content().bytes(PNG));
    }

    @Test
    void 요청의_ContentType과_확장자가_아니라_올릴_때_확인한_형식으로_준다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-type.com");
        String body = upload(writer, "photo.gif", "text/html", PNG)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/png"))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(get("/api/attachments/" + idOf(body)).session(writer))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void 확장자만_바꾼_다른_형식_SVG_빈_파일_없는_파일은_400() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-invalid.com");

        upload(writer, "page.png", "image/png", "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: JPEG, PNG, GIF, WebP 이미지만 올릴 수 있습니다."));
        upload(writer, "logo.svg", "image/svg+xml",
                "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: JPEG, PNG, GIF, WebP 이미지만 올릴 수 있습니다."));
        upload(writer, "empty.png", "image/png", new byte[0])
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: 빈 파일은 올릴 수 없습니다."));
        mockMvc.perform(multipart("/api/attachments").session(writer))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: 빈 파일은 올릴 수 없습니다."));
        assertThat(jdbcTemplate.queryForObject("select count(*) from attachment a join member m on a.uploader_id = m.id"
                + " where m.email = ?", Long.class, "writer@attach-invalid.com")).isZero();
    }

    @Test
    void 크기_한도를_넘으면_413() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-large.com");
        byte[] large = Arrays.copyOf(PNG, 5 * 1024 * 1024 + 1); // MockMvc는 multipart 설정을 거치지 않아 서비스의 확인을 본다

        upload(writer, "large.png", "image/png", large)
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.message").value("file: 파일이 너무 큽니다."));
    }

    @Test
    void 글_하나에_한도보다_많이_붙이면_400() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-count.com");
        Long[] ids = new Long[6];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = uploadPng(writer);
        }

        writePost(writer, ids)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("attachmentIds: 글 하나에 붙일 수 있는 파일 수를 넘었습니다."));
        long postId = createPost(writer, Arrays.copyOf(ids, 5));
        editPost(writer, postId, json(ids)).andExpect(status().isBadRequest());
        assertThat(postIdOf(ids[5])).isNull();
    }

    @Test
    void 남의_파일_이미_붙은_파일_없는_파일을_붙이면_400이고_글이_저장되지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-owner.com");
        MockHttpSession other = signUpAndLogin("other@attach-owner.com");
        long othersFile = uploadPng(other);
        long attached = uploadPng(writer);
        long postId = createPost(writer, attached);
        long posts = jdbcTemplate.queryForObject("select count(*) from post", Long.class);

        for (long id : new long[]{othersFile, attached, 999_999L}) {
            writePost(writer, id)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("attachmentIds: 붙일 수 없는 파일입니다. (직접 올리지 않았거나 다른 글에 붙은 파일)"));
        }

        assertThat(jdbcTemplate.queryForObject("select count(*) from post", Long.class)).isEqualTo(posts);
        assertThat(postIdOf(othersFile)).isNull();
        assertThat(postIdOf(attached)).isEqualTo(postId);
        mockMvc.perform(post("/api/posts").session(writer).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문", "attachmentIds": [0]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("attachmentIds[0]: 파일 id가 올바르지 않습니다."));
    }

    @Test
    void 수정은_보낸_목록으로_첨부를_바꾸고_빼면_그대로_두며_빈_배열은_모두_뗀다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-edit.com");
        long a = uploadPng(writer);
        long b = uploadPng(writer);
        long c = uploadPng(writer);
        long postId = createPost(writer, a, b);

        editPost(writer, postId, json(b, c))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments.length()").value(2))
                .andExpect(jsonPath("$.attachments[0].id").value(b))
                .andExpect(jsonPath("$.attachments[1].id").value(c));
        assertThat(postIdOf(a)).isNull(); // 떼어져 정리 대상
        assertThat(jdbcTemplate.queryForObject("select count(*) from post_revision where post_id = ?", Long.class,
                postId)).as("첨부만 바꾸면 이력을 남기지 않는다").isZero();

        editPost(writer, postId, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments.length()").value(2));

        editPost(writer, postId, "[]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments.length()").value(0));
        assertThat(postIdOf(b)).isNull();
        assertThat(postIdOf(c)).isNull();
    }

    @Test
    void 붙지_않은_파일은_올린_회원만_받는다() throws Exception {
        MockHttpSession uploader = signUpAndLogin("uploader@attach-orphan-view.com");
        MockHttpSession other = signUpAndLogin("other@attach-orphan-view.com");
        long id = uploadPng(uploader);

        mockMvc.perform(get("/api/attachments/" + id).session(uploader)).andExpect(status().isOk());
        mockMvc.perform(get("/api/attachments/" + id).session(other))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("파일을 찾을 수 없습니다."));
        mockMvc.perform(get("/api/attachments/" + id)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/attachments/999999")).andExpect(status().isNotFound());
    }

    @Test
    void 신고로_숨긴_글의_파일은_작성자와_관리자만_받고_상세의_첨부도_가린다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-hidden.com");
        MockHttpSession other = signUpAndLogin("other@attach-hidden.com");
        MockHttpSession admin = signUpAndLogin("admin@attach-hidden.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", "admin@attach-hidden.com");
        long id = uploadPng(writer);
        long postId = createPost(writer, id);
        jdbcTemplate.update("update post set hidden_at = current_timestamp where id = ?", postId);

        mockMvc.perform(get("/api/attachments/" + id)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/attachments/" + id).session(other)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/attachments/" + id).session(writer)).andExpect(status().isOk());
        mockMvc.perform(get("/api/attachments/" + id).session(admin)).andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/" + postId).session(other))
                .andExpect(jsonPath("$.hidden").value(true))
                .andExpect(jsonPath("$.attachments.length()").value(0));
        mockMvc.perform(get("/api/posts/" + postId).session(writer))
                .andExpect(jsonPath("$.attachments.length()").value(1));
    }

    @Test
    void 글을_지우면_첨부가_떼어지고_정리_작업이_오래된_고아_파일을_디스크와_DB에서_지운다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-cleanup.com");
        long attached = uploadPng(writer);
        long fresh = uploadPng(writer);
        long postId = createPost(writer, attached);
        Path attachedFile = storedFile(attached);
        Path freshFile = storedFile(fresh);
        assertThat(attachedFile).exists();

        mockMvc.perform(delete("/api/posts/" + postId).session(writer)).andExpect(status().isNoContent());
        assertThat(attachmentRows(attached)).as("행은 남고 떼어진다").isOne();
        assertThat(postIdOf(attached)).isNull();
        mockMvc.perform(get("/api/attachments/" + attached)).andExpect(status().isNotFound());

        jdbcTemplate.update("update attachment set created_at = ? where id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusHours(25)), attached);
        attachmentService.deleteOrphans(LocalDateTime.now());

        assertThat(attachmentRows(attached)).isZero();
        assertThat(attachedFile).doesNotExist();
        assertThat(attachmentRows(fresh)).as("24시간이 지나지 않은 고아 파일은 남는다").isOne();
        assertThat(freshFile).exists();
    }

    @Test
    void 오래되어도_글에_붙은_파일은_정리하지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-keep.com");
        long id = uploadPng(writer);
        createPost(writer, id);
        jdbcTemplate.update("update attachment set created_at = ? where id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusDays(30)), id);

        attachmentService.deleteOrphans(LocalDateTime.now());

        assertThat(attachmentRows(id)).isOne();
        assertThat(storedFile(id)).exists();
    }

    @Test
    void 정지_회원과_미인증_회원은_올릴_수_없다() throws Exception {
        MockHttpSession suspended = signUpAndLogin("suspended@attach-403.com");
        jdbcTemplate.update("update member set suspended = true, suspended_until = ? where email = ?",
                Timestamp.from(Instant.now().plus(1, ChronoUnit.DAYS)), "suspended@attach-403.com");
        MockHttpSession unverified = signUpAndLogin("unverified@attach-403.com", false);

        upload(suspended, "cat.png", "image/png", PNG)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("정지된 회원입니다.")));
        upload(unverified, "cat.png", "image/png", PNG)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("이메일 인증이 필요합니다."));
    }

    @Test
    void 경로_조작이_담긴_원래_이름은_DB에만_남고_저장_위치에_쓰이지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-path.com");
        String name = "../../escape-attempt.png";

        long id = idOf(upload(writer, name, "image/png", PNG)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.originalName").value(name))
                .andReturn().getResponse().getContentAsString());

        Path stored = storedFile(id);
        assertThat(stored.getFileName().toString()).matches("[0-9a-f-]{36}");
        assertThat(stored).exists();
        assertThat(stored.getParent()).isEqualTo(Path.of(dir));
        assertThat(Path.of(dir).resolve(name).normalize()).doesNotExist();
        assertThat(Files.readAllBytes(stored)).isEqualTo(PNG);
    }

    @Test
    void 원래_이름이_255자를_넘으면_잘라_저장한다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-longname.com");
        String name = "가".repeat(300) + ".png";

        upload(writer, name, "image/png", PNG)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.originalName").value("가".repeat(255)));
    }

    @Test
    void 같은_파일을_두_글에_동시에_붙이면_한쪽만_성공한다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                long file = uploadPng(writer);
                long existing = createPost(writer);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                results.add(executor.submit(() -> {
                    start.await();
                    return writePost(writer, file).andReturn().getResponse().getStatus();
                }));
                results.add(executor.submit(() -> {
                    start.await();
                    return editPost(writer, existing, json(file)).andReturn().getResponse().getStatus();
                }));
                start.countDown();

                int created = results.get(0).get(10, TimeUnit.SECONDS);
                int edited = results.get(1).get(10, TimeUnit.SECONDS);
                assertThat(created).as("round %d create", round).isIn(201, 400);
                assertThat(edited).as("round %d edit", round).isIn(200, 400);
                assertThat(created == 201).as("round %d: 한쪽만 성공", round).isNotEqualTo(edited == 200);
                Long postId = postIdOf(file);
                assertThat(postId).as("round %d", round).isNotNull();
                assertThat(jdbcTemplate.queryForObject("select count(*) from attachment where post_id = ?", Long.class,
                        postId)).isOne();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 수정에서도_남의_파일_다른_글의_파일_없는_파일을_붙이면_400이고_첨부가_바뀌지_않는다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-edit-invalid.com");
        MockHttpSession other = signUpAndLogin("other@attach-edit-invalid.com");
        long mine = uploadPng(writer);
        long postId = createPost(writer, mine);
        long onOtherPost = uploadPng(writer);
        createPost(writer, onOtherPost);
        long othersFile = uploadPng(other);

        for (long id : new long[]{othersFile, onOtherPost, 999_999L}) {
            editPost(writer, postId, json(id))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("attachmentIds: 붙일 수 없는 파일입니다. (직접 올리지 않았거나 다른 글에 붙은 파일)"));
        }
        assertThat(postIdOf(mine)).isEqualTo(postId);
    }

    @Test
    void 원래_이름의_제어_문자는_바꿔_저장한다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-ctrl.com");

        upload(writer, "a\u0000b\u0007.png", "image/png", PNG)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.originalName").value("a_b_.png"));
    }

    @Test
    void 행은_있는데_디스크_파일이_없으면_404() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-nofile.com");
        long id = uploadPng(writer);
        Files.delete(storedFile(id));

        mockMvc.perform(get("/api/attachments/" + id).session(writer))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("파일을 찾을 수 없습니다."));
    }

    @Test
    void 첨부를_바꾸는_수정과_글_삭제가_겹쳐도_500이_없고_첨부는_떼어진다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-delete-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                long before = uploadPng(writer);
                long after = uploadPng(writer);
                long postId = createPost(writer, before);
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> edit = executor.submit(() -> {
                    start.await();
                    return editPost(writer, postId, json(after)).andReturn().getResponse().getStatus();
                });
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/posts/" + postId).session(writer))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(deletion.get(10, TimeUnit.SECONDS)).as("round %d delete", round).isEqualTo(204);
                assertThat(edit.get(10, TimeUnit.SECONDS)).as("round %d edit", round).isIn(200, 404);
                assertThat(postIdOf(before)).as("round %d", round).isNull();
                assertThat(postIdOf(after)).as("round %d", round).isNull();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 오래된_고아_파일을_붙이는_요청과_정리가_겹치면_어느_한쪽만_이긴다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-cleanup-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                long file = uploadPng(writer);
                Path stored = storedFile(file);
                jdbcTemplate.update("update attachment set created_at = ? where id = ?",
                        Timestamp.valueOf(LocalDateTime.now().minusHours(25)), file);
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> attach = executor.submit(() -> {
                    start.await();
                    return writePost(writer, file).andReturn().getResponse().getStatus();
                });
                Future<Integer> cleanup = executor.submit(() -> {
                    start.await();
                    return attachmentService.deleteOrphans(LocalDateTime.now());
                });
                start.countDown();

                int status = attach.get(10, TimeUnit.SECONDS);
                cleanup.get(10, TimeUnit.SECONDS);
                if (status == 201) { // 붙이기가 먼저: 정리는 잠근 뒤 다시 확인해 지우지 않는다
                    assertThat(postIdOf(file)).as("round %d", round).isNotNull();
                    assertThat(stored).as("round %d", round).exists();
                } else { // 정리가 먼저: 없는 파일이라 400
                    assertThat(status).as("round %d", round).isEqualTo(400);
                    assertThat(attachmentRows(file)).as("round %d", round).isZero();
                    assertThat(stored).as("round %d", round).doesNotExist();
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }

    // 붙지 않은 파일 지우기·목록(docs/52)

    private ResultActions deleteFile(MockHttpSession session, long id) throws Exception {
        return mockMvc.perform(delete("/api/attachments/" + id).session(session));
    }

    @Test
    void 붙지_않은_내_파일을_지우면_DB와_디스크에서_없어지고_다시_지우면_404() throws Exception {
        MockHttpSession uploader = signUpAndLogin("uploader@attach-remove.com");
        long id = uploadPng(uploader);
        Path stored = storedFile(id);
        assertThat(stored).exists();

        deleteFile(uploader, id).andExpect(status().isNoContent());

        assertThat(attachmentRows(id)).isZero();
        assertThat(stored).doesNotExist();
        mockMvc.perform(get("/api/attachments/" + id).session(uploader)).andExpect(status().isNotFound());
        deleteFile(uploader, id).andExpect(status().isNotFound());
        writePost(uploader, id).andExpect(status().isBadRequest());
    }

    @Test
    void 남의_파일은_관리자도_지울_수_없고_없는_파일과_같은_404() throws Exception {
        MockHttpSession uploader = signUpAndLogin("uploader@attach-remove-other.com");
        MockHttpSession admin = signUpAndLogin("admin@attach-remove-other.com");
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", "admin@attach-remove-other.com");
        long unattached = uploadPng(uploader);
        long attached = uploadPng(uploader);
        createPost(uploader, attached);

        for (long id : new long[]{unattached, attached, 999999}) {
            deleteFile(admin, id).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("파일을 찾을 수 없습니다."));
        }
        mockMvc.perform(delete("/api/attachments/" + unattached)).andExpect(status().isUnauthorized());

        assertThat(storedFile(unattached)).exists();
        assertThat(storedFile(attached)).exists();
    }

    @Test
    void 글에_붙은_파일은_409이고_글에서_빼거나_글을_지우면_지울_수_있다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-remove-used.com");
        long edited = uploadPng(writer);
        long deleted = uploadPng(writer);
        long editedPost = createPost(writer, edited);
        long deletedPost = createPost(writer, deleted);

        deleteFile(writer, edited).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("글에 붙은 파일은 지울 수 없습니다. 글에서 먼저 빼 주세요."));
        assertThat(storedFile(edited)).exists();
        mockMvc.perform(get("/api/posts/" + editedPost)).andExpect(jsonPath("$.attachments[0].id").value(edited));

        editPost(writer, editedPost, "[]").andExpect(status().isOk());
        mockMvc.perform(delete("/api/posts/" + deletedPost).session(writer)).andExpect(status().isNoContent());
        for (long id : new long[]{edited, deleted}) {
            Path stored = storedFile(id);
            deleteFile(writer, id).andExpect(status().isNoContent());
            assertThat(stored).doesNotExist();
        }
    }

    @Test
    void 정지된_회원도_붙지_않은_자기_파일을_지울_수_있다() throws Exception {
        MockHttpSession suspended = signUpAndLogin("suspended@attach-remove.com");
        long id = uploadPng(suspended);
        jdbcTemplate.update("update member set suspended = true, suspended_until = ? where email = ?",
                Timestamp.from(Instant.now().plus(1, ChronoUnit.DAYS)), "suspended@attach-remove.com");

        deleteFile(suspended, id).andExpect(status().isNoContent());
        assertThat(attachmentRows(id)).isZero();
    }

    @Test
    void 지우는_트랜잭션이_롤백되면_행과_디스크_파일이_남는다() throws Exception {
        String email = "rollback@attach-remove.com";
        long id = uploadPng(signUpAndLogin(email));

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            attachmentService.delete(email, id);
            status.setRollbackOnly();
        });

        assertThat(attachmentRows(id)).isOne();
        assertThat(storedFile(id)).exists();
    }

    @Test
    void 지우기와_글에_붙이기가_겹치면_어느_한쪽만_이긴다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-remove-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                long file = uploadPng(writer);
                Path stored = storedFile(file);
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> attach = executor.submit(() -> {
                    start.await();
                    return writePost(writer, file).andReturn().getResponse().getStatus();
                });
                Future<Integer> remove = executor.submit(() -> {
                    start.await();
                    return deleteFile(writer, file).andReturn().getResponse().getStatus();
                });
                start.countDown();

                List<Integer> statuses = List.of(attach.get(10, TimeUnit.SECONDS), remove.get(10, TimeUnit.SECONDS));
                assertThat(statuses).as("round %d", round).isIn(List.of(201, 409), List.of(400, 204));
                if (statuses.get(0) == 201) {
                    assertThat(postIdOf(file)).as("round %d", round).isNotNull();
                    assertThat(stored).as("round %d", round).exists();
                } else {
                    assertThat(attachmentRows(file)).as("round %d", round).isZero();
                    assertThat(stored).as("round %d", round).doesNotExist();
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 같은_파일을_동시에_지우면_한_번만_204이고_나머지는_404() throws Exception {
        MockHttpSession uploader = signUpAndLogin("uploader@attach-remove-twice.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                long file = uploadPng(uploader);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    results.add(executor.submit(() -> {
                        start.await();
                        return deleteFile(uploader, file).andReturn().getResponse().getStatus();
                    }));
                }
                start.countDown();

                assertThat(List.of(results.get(0).get(10, TimeUnit.SECONDS), results.get(1).get(10, TimeUnit.SECONDS)))
                        .as("round %d", round).containsExactlyInAnyOrder(204, 404);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 목록은_붙지_않은_내_파일만_최신순_페이지로_준다() throws Exception {
        MockHttpSession member = signUpAndLogin("member@attach-list.com");
        uploadPng(signUpAndLogin("other@attach-list.com"));
        long detached = uploadPng(member);
        long attached = uploadPng(member);
        long fresh = uploadPng(member);
        long postId = createPost(member, detached);
        createPost(member, attached);
        editPost(member, postId, "[]").andExpect(status().isOk());

        mockMvc.perform(get("/api/members/me/attachments").session(member))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(fresh))
                .andExpect(jsonPath("$.content[1].id").value(detached));
        mockMvc.perform(get("/api/members/me/attachments").param("page", "1").param("size", "1").session(member))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(detached));
    }

    @Test
    void 미인증_회원도_붙지_않은_자기_파일을_지울_수_있다() throws Exception {
        String email = "unverified@attach-remove.com";
        MockHttpSession member = signUpAndLogin(email);
        long id = uploadPng(member);
        jdbcTemplate.update("update member set email_verified_at = null where email = ?", email);

        deleteFile(member, id).andExpect(status().isNoContent());
        assertThat(attachmentRows(id)).isZero();
    }

    @Test
    void 붙이는_트랜잭션이_먼저_잠그면_지우기는_기다렸다가_409() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-remove-wait.com");
        long file = uploadPng(writer);
        long postId = createPost(writer);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> remove = new TransactionTemplate(transactionManager).execute(status -> {
                jdbcTemplate.update("update attachment set post_id = ? where id = ?", postId, file);
                Future<Integer> waiting = executor.submit(
                        () -> deleteFile(writer, file).andReturn().getResponse().getStatus());
                // 커밋하기 전에는 끝나지 않는다: 행 잠금을 기다린다
                assertThatThrownBy(() -> waiting.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                return waiting;
            });

            assertThat(remove.get(10, TimeUnit.SECONDS)).isEqualTo(409);
            assertThat(postIdOf(file)).isEqualTo(postId);
            assertThat(storedFile(file)).exists();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 파일_지우기와_글_삭제가_겹쳐도_500이_없고_글은_지워진다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@attach-remove-postdelete.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                long file = uploadPng(writer);
                Path stored = storedFile(file);
                long postId = createPost(writer, file);
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> removePost = executor.submit(() -> {
                    start.await();
                    return mockMvc.perform(delete("/api/posts/" + postId).session(writer)).andReturn().getResponse().getStatus();
                });
                Future<Integer> removeFile = executor.submit(() -> {
                    start.await();
                    return deleteFile(writer, file).andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(removePost.get(10, TimeUnit.SECONDS)).as("round %d", round).isEqualTo(204);
                int status = removeFile.get(10, TimeUnit.SECONDS);
                assertThat(status).as("round %d", round).isIn(204, 409);
                assertThat(attachmentRows(file)).as("round %d", round).isEqualTo(status == 204 ? 0 : 1);
                assertThat(Files.exists(stored)).as("round %d", round).isEqualTo(status == 409);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 지우기와_정리_작업이_겹쳐도_500이_없고_파일은_지워진다() throws Exception {
        MockHttpSession uploader = signUpAndLogin("uploader@attach-remove-cleanup.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                long file = uploadPng(uploader);
                Path stored = storedFile(file);
                jdbcTemplate.update("update attachment set created_at = ? where id = ?",
                        Timestamp.valueOf(LocalDateTime.now().minusHours(25)), file);
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> remove = executor.submit(() -> {
                    start.await();
                    return deleteFile(uploader, file).andReturn().getResponse().getStatus();
                });
                Future<Integer> cleanup = executor.submit(() -> {
                    start.await();
                    return attachmentService.deleteOrphans(LocalDateTime.now());
                });
                start.countDown();

                assertThat(remove.get(10, TimeUnit.SECONDS)).as("round %d", round).isIn(204, 404);
                cleanup.get(10, TimeUnit.SECONDS);
                assertThat(attachmentRows(file)).as("round %d", round).isZero();
                assertThat(stored).as("round %d", round).doesNotExist();
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
