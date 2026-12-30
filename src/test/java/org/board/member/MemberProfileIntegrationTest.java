package org.board.member;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 회원 프로필(docs/53). 올리기 한도(429)는 WriteRateLimitIntegrationTest, 실제 서버의 multipart PUT과 롤백은
 * AttachmentUploadServerTest에서 본다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MemberProfileIntegrationTest {

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1};
    static final byte[] GIF = {'G', 'I', 'F', '8', '9', 'a', 0, 0};

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Value("${board.attachment.dir}")
    String dir;

    private record User(long id, String email, MockHttpSession session) {
    }

    private User signUp(String email, boolean verified) throws Exception {
        long id = idOf(mockMvc.perform(post("/api/members").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email": "%s", "password": "password1", "nickname": "회원"}
                        """.formatted(email)))
                .andExpect(status().isCreated()));
        if (verified) {
            MemberFixtures.verifyEmail(jdbcTemplate, email);
        }
        MockHttpSession session = (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        return new User(id, email, session);
    }

    private User signUp(String email) throws Exception {
        return signUp(email, true);
    }

    private User signUpAdmin(String email) throws Exception {
        User admin = signUp(email);
        jdbcTemplate.update("update member set role = 'ADMIN' where id = ?", admin.id());
        return admin;
    }

    private static long idOf(ResultActions result) throws Exception {
        return Long.parseLong(result.andReturn().getResponse().getContentAsString()
                .replaceAll("(?s)^\\{\"id\":([0-9]+).*", "$1"));
    }

    private ResultActions changeImage(User user, byte[] bytes) throws Exception {
        return mockMvc.perform(multipart(HttpMethod.PUT, "/api/members/me/profile-image")
                .file(new MockMultipartFile("file", "a.png", "image/png", bytes)).session(user.session()));
    }

    private ResultActions update(User user, String json) throws Exception {
        return mockMvc.perform(patch("/api/members/me").session(user.session())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions profile(long id) throws Exception {
        return mockMvc.perform(get("/api/members/" + id));
    }

    private long write(User user, String path, String json) throws Exception {
        return idOf(mockMvc.perform(post(path).session(user.session())
                .contentType(MediaType.APPLICATION_JSON).content(json)).andExpect(status().isCreated()));
    }

    private long writePost(User user, String board) throws Exception {
        return write(user, "/api/posts", """
                {"board": "%s", "title": "제목", "content": "본문"}
                """.formatted(board));
    }

    private long writeComment(User user, long postId, Long parentId) throws Exception {
        return write(user, "/api/posts/" + postId + "/comments", """
                {"content": "댓글", "parentId": %s}
                """.formatted(parentId));
    }

    private Path imageFile(User user) {
        String name = jdbcTemplate.queryForObject("select profile_image_name from member where id = ?", String.class,
                user.id());
        return name == null ? null : Path.of(dir).resolve(name);
    }

    private void suspend(User user) {
        jdbcTemplate.update("update member set suspended = true where id = ?", user.id());
    }

    @Test
    void 로그인_없이_프로필을_보고_이메일_정지_역할은_나오지_않는다() throws Exception {
        User user = signUp("a@profile-view.com");
        update(user, "{\"bio\": \"안녕하세요\"}").andExpect(status().isOk());
        suspend(user);

        profile(user.id()).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(10))
                .andExpect(jsonPath("$.id").value(user.id()))
                .andExpect(jsonPath("$.nickname").value("회원"))
                .andExpect(jsonPath("$.bio").value("안녕하세요"))
                .andExpect(jsonPath("$.profileImageUrl").value(nullValue()))
                .andExpect(jsonPath("$.joinedAt").isNotEmpty())
                .andExpect(jsonPath("$.postCount").value(0))
                .andExpect(jsonPath("$.commentCount").value(0))
                .andExpect(jsonPath("$.blocked").value(false));
    }

    @Test
    void 없는_회원과_탈퇴한_회원은_404이고_내_정보는_여전히_로그인이_필요하다() throws Exception {
        User user = signUp("a@profile-missing.com");
        mockMvc.perform(delete("/api/members/me").session(user.session()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\": \"password1\"}")).andExpect(status().isNoContent());

        profile(user.id()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("탈퇴한 회원입니다."));
        mockMvc.perform(get("/api/members/" + user.id() + "/profile-image")).andExpect(status().isNotFound());
        profile(999_999_999L).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/members/999999999/profile-image")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/members/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void 글_수는_비로그인_회원_글_목록과_같고_댓글_수는_삭제_표시와_숨긴_것을_세지_않는다() throws Exception {
        User user = signUpAdmin("a@profile-count.com"); // 공지도 쓸 수 있게
        long post = writePost(user, "FREE");
        writePost(user, "NOTICE");
        long hiddenPost = writePost(user, "FREE");
        long comment = writeComment(user, post, null);
        writeComment(user, post, comment);
        long deleted = writeComment(user, post, null);
        writeComment(user, post, deleted); // 답글이 있어 지워도 삭제 표시만 된다
        long hidden = writeComment(user, post, null);
        writeComment(user, hiddenPost, null);
        mockMvc.perform(delete("/api/comments/" + deleted).session(user.session())).andExpect(status().isNoContent());
        jdbcTemplate.update("update comment set hidden_at = current_timestamp where id = ?", hidden);
        jdbcTemplate.update("update post set hidden_at = current_timestamp where id = ?", hiddenPost);

        mockMvc.perform(get("/api/members/" + user.id() + "/posts"))
                .andExpect(jsonPath("$.posts.totalElements").value(2));
        profile(user.id()).andExpect(jsonPath("$.postCount").value(2))
                .andExpect(jsonPath("$.commentCount").value(3)); // comment, 그 답글, 삭제 표시된 댓글의 답글
    }

    @Test
    void 내가_차단한_회원이면_blocked가_true이고_상대에게는_false다() throws Exception {
        User me = signUp("me@profile-block.com");
        User other = signUp("other@profile-block.com");
        mockMvc.perform(post("/api/members/" + other.id() + "/block").session(me.session()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/members/" + other.id()).session(me.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.blocked").value(true));
        mockMvc.perform(get("/api/members/" + me.id()).session(other.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.blocked").value(false));
        profile(other.id()).andExpect(jsonPath("$.blocked").value(false));
    }

    @Test
    void 보낸_필드만_바꾸고_자기소개를_비울_수_있다() throws Exception {
        User user = signUp("a@profile-bio.com", false); // 미인증이어도 된다
        update(user, "{\"bio\": \"  소개  \"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("회원")).andExpect(jsonPath("$.bio").value("소개"));
        update(user, "{\"nickname\": \"새닉\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("새닉")).andExpect(jsonPath("$.bio").value("소개"));
        update(user, "{\"bio\": \" \"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("새닉")).andExpect(jsonPath("$.bio").value(nullValue()));

        update(user, "{\"bio\": \"" + "가".repeat(200) + "\"}").andExpect(status().isOk());
        update(user, "{\"bio\": \"" + "가".repeat(201) + "\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("bio: 자기소개는 200자 이하여야 합니다."));
        update(user, "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("nickname: 닉네임이나 자기소개 중 하나는 있어야 합니다."));
        update(user, "{\"nickname\": \"\", \"bio\": \"x\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("nickname: 닉네임은 필수입니다."));
    }

    @Test
    void 정지된_회원은_자기소개와_이미지를_바꿀_수_없지만_이미지를_지울_수_있다() throws Exception {
        User user = signUp("a@profile-suspended.com");
        changeImage(user, PNG).andExpect(status().isOk());
        Path file = imageFile(user);
        suspend(user);

        update(user, "{\"bio\": \"x\"}").andExpect(status().isForbidden());
        changeImage(user, GIF).andExpect(status().isForbidden());
        assertThat(file).exists();
        mockMvc.perform(delete("/api/members/me/profile-image").session(user.session()))
                .andExpect(status().isNoContent());
        assertThat(file).doesNotExist();
    }

    @Test
    void 이미지를_올리면_누구나_받고_확인한_형식과_보안_헤더가_붙는다() throws Exception {
        User user = signUp("a@profile-image.com");
        mockMvc.perform(get("/api/members/" + user.id() + "/profile-image")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("프로필 이미지가 없습니다."));

        changeImage(user, GIF).andExpect(status().isOk()) // 이름·Content-Type은 png지만 내용은 GIF
                .andExpect(jsonPath("$.profileImageUrl")
                        .value(startsWith("/api/members/" + user.id() + "/profile-image?v=")));

        String url = jsonUrl(user);
        mockMvc.perform(get(url)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/gif"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; sandbox"))
                .andExpect(header().string("Cache-Control", "max-age=3600, private"))
                .andExpect(content().bytes(GIF));
    }

    private String jsonUrl(User user) throws Exception {
        String url = profile(user.id()).andReturn().getResponse().getContentAsString()
                .replaceAll(".*\"profileImageUrl\":\"([^\"]+)\".*", "$1");
        assertThat(url).startsWith("/api/members/");
        return url;
    }

    @Test
    void 이미지를_바꾸거나_지우거나_탈퇴하면_이전_파일이_디스크에서_없어진다() throws Exception {
        User user = signUp("a@profile-replace.com");
        changeImage(user, PNG).andExpect(status().isOk());
        Path first = imageFile(user);
        String firstUrl = jsonUrl(user);
        assertThat(first).exists();

        changeImage(user, GIF).andExpect(status().isOk());
        Path second = imageFile(user);
        assertThat(first).doesNotExist();
        assertThat(second).exists();
        assertThat(jsonUrl(user)).isNotEqualTo(firstUrl);

        for (int i = 0; i < 2; i++) { // 없어도 204
            mockMvc.perform(delete("/api/members/me/profile-image").session(user.session()))
                    .andExpect(status().isNoContent());
        }
        assertThat(second).doesNotExist();
        profile(user.id()).andExpect(jsonPath("$.profileImageUrl").value(nullValue()));

        changeImage(user, PNG).andExpect(status().isOk());
        update(user, "{\"bio\": \"소개\"}").andExpect(status().isOk());
        Path third = imageFile(user);
        mockMvc.perform(delete("/api/members/me").session(user.session()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\": \"password1\"}")).andExpect(status().isNoContent());
        assertThat(third).doesNotExist();
        assertThat(jdbcTemplate.queryForMap(
                "select bio, profile_image_name, profile_image_type from member where id = ?", user.id()).values())
                .containsOnlyNulls();
    }

    @Test
    void 잘못된_파일은_400_큰_파일은_413_미인증은_403_비로그인은_401() throws Exception {
        User user = signUp("a@profile-invalid.com");
        changeImage(user, "<svg/>".getBytes(StandardCharsets.UTF_8)).andExpect(status().isBadRequest());
        changeImage(user, new byte[0]).andExpect(status().isBadRequest());
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/members/me/profile-image").session(user.session()))
                .andExpect(status().isBadRequest());
        changeImage(user, Arrays.copyOf(PNG, 2 * 1024 * 1024 + 1)).andExpect(status().isContentTooLarge());
        assertThat(imageFile(user)).isNull();
        changeImage(user, Arrays.copyOf(PNG, 2 * 1024 * 1024)).andExpect(status().isOk());

        changeImage(signUp("b@profile-invalid.com", false), PNG).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("이메일 인증이 필요합니다."));
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/members/me/profile-image")
                .file(new MockMultipartFile("file", PNG))).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/members/me/profile-image")).andExpect(status().isUnauthorized());
    }

    @Test
    void 같은_회원이_동시에_바꿔도_500이_없고_파일이_하나만_남는다() throws Exception {
        User user = signUp("a@profile-race.com");
        int threads = 4;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            for (int round = 0; round < 5; round++) {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<String>> results = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    results.add(executor.submit(() -> {
                        start.await();
                        return changeImage(user, PNG).andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString();
                    }));
                }
                start.countDown();
                List<String> versions = new ArrayList<>();
                for (Future<String> result : results) {
                    versions.add(result.get(10, TimeUnit.SECONDS).replaceAll(".*v=([^\"]+)\".*", "$1"));
                }

                assertThat(versions).doesNotHaveDuplicates();
                String current = imageFile(user).getFileName().toString();
                try (var files = Files.list(Path.of(dir))) { // 이 회원이 올린 파일 중 지금 것만 남는다
                    assertThat(files.map(f -> f.getFileName().toString())
                            .filter(name -> versions.stream().anyMatch(name::startsWith))).containsExactly(current);
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 글과_댓글_응답에_작성자_이미지가_나오고_작성자를_가리면_이미지도_가린다() throws Exception {
        User writer = signUp("writer@profile-author.com");
        User viewer = signUp("viewer@profile-author.com");
        changeImage(writer, PNG).andExpect(status().isOk());
        String url = jsonUrl(writer);
        long post = writePost(writer, "FREE");
        long parent = writeComment(writer, post, null);
        writeComment(writer, post, parent);
        mockMvc.perform(post("/api/posts/" + post + "/bookmarks").session(viewer.session()));

        mockMvc.perform(get("/api/posts/" + post)).andExpect(jsonPath("$.authorImageUrl").value(url));
        mockMvc.perform(get("/api/members/" + writer.id() + "/posts"))
                .andExpect(jsonPath("$.posts.content[0].authorImageUrl").value(url));
        mockMvc.perform(get("/api/members/me/bookmarks").session(viewer.session()))
                .andExpect(jsonPath("$.content[0].authorImageUrl").value(url));
        mockMvc.perform(get("/api/posts/" + post + "/comments"))
                .andExpect(jsonPath("$.content[0].authorImageUrl").value(url))
                .andExpect(jsonPath("$.content[0].replies[0].authorImageUrl").value(url));

        // 이미지가 없는 작성자는 null
        long plain = writePost(viewer, "FREE");
        mockMvc.perform(get("/api/posts/" + plain)).andExpect(jsonPath("$.authorId").value(viewer.id()))
                .andExpect(jsonPath("$.authorImageUrl").value(nullValue()));

        // 차단한 회원의 댓글
        mockMvc.perform(post("/api/members/" + writer.id() + "/block").session(viewer.session()));
        mockMvc.perform(get("/api/posts/" + post + "/comments").session(viewer.session()))
                .andExpect(jsonPath("$.content[0].blocked").value(true))
                .andExpect(jsonPath("$.content[0].authorImageUrl").value(nullValue()));

        // 삭제 표시된 댓글, 신고로 숨긴 답글
        jdbcTemplate.update("update comment set hidden_at = current_timestamp where parent_id = ?", parent);
        mockMvc.perform(delete("/api/comments/" + parent).session(writer.session())).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/posts/" + post + "/comments"))
                .andExpect(jsonPath("$.content[0].deleted").value(true))
                .andExpect(jsonPath("$.content[0].authorImageUrl").value(nullValue()))
                .andExpect(jsonPath("$.content[0].replies[0].hidden").value(true))
                .andExpect(jsonPath("$.content[0].replies[0].authorImageUrl").value(nullValue()));
    }

    @Test
    void 관리자가_프로필을_초기화하면_닉네임만_남고_작업_기록에_남는다() throws Exception {
        User admin = signUpAdmin("admin@profile-reset.com");
        User user = signUp("a@profile-reset.com");
        update(user, "{\"bio\": \"나쁜 소개\"}").andExpect(status().isOk());
        changeImage(user, PNG).andExpect(status().isOk());
        Path file = imageFile(user);
        String resetUrl = "/api/admin/members/" + user.id() + "/profile";

        mockMvc.perform(delete(resetUrl)).andExpect(status().isUnauthorized());
        mockMvc.perform(delete(resetUrl).session(user.session())).andExpect(status().isForbidden());
        assertThat(file).exists();
        for (int i = 0; i < 2; i++) { // 두 번째는 지울 것이 없어 기록하지 않는다
            mockMvc.perform(delete(resetUrl).session(admin.session())).andExpect(status().isNoContent());
        }

        assertThat(file).doesNotExist();
        profile(user.id()).andExpect(jsonPath("$.nickname").value("회원"))
                .andExpect(jsonPath("$.bio").value(nullValue()))
                .andExpect(jsonPath("$.profileImageUrl").value(nullValue()));
        mockMvc.perform(get("/api/admin/audit-logs").param("action", "PROFILE_RESET")
                        .param("adminId", String.valueOf(admin.id())).session(admin.session()))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].targetId").value(String.valueOf(user.id())));
        mockMvc.perform(delete("/api/admin/members/999999999/profile").session(admin.session()))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/members/me").session(user.session()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\": \"password1\"}")).andExpect(status().isNoContent());
        mockMvc.perform(delete(resetUrl).session(admin.session())).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("탈퇴한 회원입니다."));

        // 관리자 자신의 프로필도 된다
        changeImage(admin, PNG).andExpect(status().isOk());
        Path own = imageFile(admin);
        mockMvc.perform(delete("/api/admin/members/" + admin.id() + "/profile").session(admin.session()))
                .andExpect(status().isNoContent());
        assertThat(own).doesNotExist();
    }
}
