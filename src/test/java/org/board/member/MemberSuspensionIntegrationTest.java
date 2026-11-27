package org.board.member;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 회원 정지(docs/21). 세션 모드. JWT 모드는 JwtMemberSuspensionIntegrationTest. */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class MemberSuspensionIntegrationTest {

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
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    private MockHttpSession admin(String email) throws Exception {
        MockHttpSession session = signUpAndLogin(email);
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", email);
        return session;
    }

    private long memberId(String email) {
        return jdbcTemplate.queryForObject("select id from member where email = ?", Long.class, email);
    }

    private ResultActions suspend(MockHttpSession admin, String body) throws Exception {
        return mockMvc.perform(put("/api/admin/members/suspension").session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions suspend(MockHttpSession admin, String email, Integer days) throws Exception {
        String daysField = days == null ? "" : "\"days\": %d, ".formatted(days);
        return suspend(admin, """
                {"email": "%s", %s"reason": "도배"}
                """.formatted(email, daysField));
    }

    private ResultActions unsuspend(MockHttpSession admin, String email) throws Exception {
        return mockMvc.perform(delete("/api/admin/members/suspension").session(admin).param("email", email));
    }

    private ResultActions writePost(MockHttpSession session) throws Exception {
        return mockMvc.perform(post("/api/posts").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title": "제목", "content": "본문"}
                        """));
    }

    private long createPost(MockHttpSession session) throws Exception {
        return idOf(writePost(session).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions writeComment(MockHttpSession session, long postId, String body) throws Exception {
        return mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private long createComment(MockHttpSession session, long postId) throws Exception {
        return idOf(writeComment(session, postId, """
                {"content": "댓글"}
                """).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions updatePost(MockHttpSession session, long postId) throws Exception {
        return mockMvc.perform(put("/api/posts/" + postId).session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title": "수정", "content": "수정 본문"}
                        """));
    }

    private ResultActions updateComment(MockHttpSession session, long commentId) throws Exception {
        return mockMvc.perform(put("/api/comments/" + commentId).session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"content": "수정 댓글"}
                        """));
    }

    private static long idOf(String body) {
        return Long.parseLong(body.replaceAll(".*?\"id\":([0-9]+).*", "$1"));
    }

    @Test
    void 관리자가_정지하면_me에_끝_시각과_사유가_나오고_해제하면_사라진다() throws Exception {
        MockHttpSession admin = admin("admin@suspend-me.com");
        MockHttpSession user = signUpAndLogin("user@suspend-me.com");

        mockMvc.perform(get("/api/members/me").session(user))
                .andExpect(jsonPath("$.suspended").value(false))
                .andExpect(jsonPath("$.suspendedUntil").doesNotExist())
                .andExpect(jsonPath("$.suspensionReason").doesNotExist());

        Instant before = Instant.now();
        suspend(admin, "USER@suspend-me.com", 7).andExpect(status().isNoContent()); // 이메일 대소문자 무시
        String until = mockMvc.perform(get("/api/members/me").session(user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suspended").value(true))
                .andExpect(jsonPath("$.suspensionReason").value("도배"))
                .andReturn().getResponse().getContentAsString()
                .replaceAll(".*\"suspendedUntil\":\"([^\"]+)\".*", "$1");
        assertThat(Instant.parse(until)).isBetween(before.plus(Duration.ofDays(7)), Instant.now().plus(Duration.ofDays(7)));

        unsuspend(admin, "user@suspend-me.com").andExpect(status().isNoContent());
        mockMvc.perform(get("/api/members/me").session(user))
                .andExpect(jsonPath("$.suspended").value(false))
                .andExpect(jsonPath("$.suspendedUntil").doesNotExist());
        // 정지되지 않은 회원을 해제해도 204
        unsuspend(admin, "user@suspend-me.com").andExpect(status().isNoContent());
    }

    @Test
    void 관리자가_아니면_403_관리자_대상은_403_없는_회원은_404다() throws Exception {
        MockHttpSession admin = admin("admin@suspend-auth.com");
        admin("other-admin@suspend-auth.com");
        MockHttpSession user = signUpAndLogin("user@suspend-auth.com");
        signUpAndLogin("target@suspend-auth.com");

        suspend(user, "target@suspend-auth.com", 7).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("권한이 없습니다."));
        unsuspend(user, "target@suspend-auth.com").andExpect(status().isForbidden());

        suspend(admin, "other-admin@suspend-auth.com", 7).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("관리자는 정지할 수 없습니다."));
        suspend(admin, "admin@suspend-auth.com", 7).andExpect(status().isForbidden()); // 자기 자신도

        suspend(admin, "nobody@suspend-auth.com", 7).andExpect(status().isNotFound());
        unsuspend(admin, "nobody@suspend-auth.com").andExpect(status().isNotFound());

        mockMvc.perform(put("/api/admin/members/suspension")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "target@suspend-auth.com", "days": 7, "reason": "도배"}
                                """))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/admin/members/suspension").param("email", "target@suspend-auth.com"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 정지된_회원은_관리자로_바꿀_수_없고_해제하면_된다() throws Exception {
        MockHttpSession admin = admin("admin@suspend-promote.com");
        signUpAndLogin("user@suspend-promote.com");
        suspend(admin, "user@suspend-promote.com", 7).andExpect(status().isNoContent());
        String promote = """
                {"email": "user@suspend-promote.com", "role": "ADMIN"}
                """;

        mockMvc.perform(put("/api/admin/members/role").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(promote))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("정지된 회원은 관리자로 바꿀 수 없습니다. 먼저 정지를 해제해 주세요."));

        unsuspend(admin, "user@suspend-promote.com").andExpect(status().isNoContent());
        mockMvc.perform(put("/api/admin/members/role").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(promote))
                .andExpect(status().isNoContent());
    }

    @Test
    void 탈퇴한_회원은_404다() throws Exception {
        MockHttpSession admin = admin("admin@suspend-left.com");
        MockHttpSession leaver = signUpAndLogin("leaver@suspend-left.com");
        mockMvc.perform(delete("/api/members/me").session(leaver)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        suspend(admin, "leaver@suspend-left.com", 7).andExpect(status().isNotFound());
    }

    @Test
    void 정지된_회원의_글_댓글_작성_수정과_신고는_403이고_해제하면_다시_된다() throws Exception {
        MockHttpSession admin = admin("admin@suspend-write.com");
        MockHttpSession user = signUpAndLogin("user@suspend-write.com");
        MockHttpSession other = signUpAndLogin("other@suspend-write.com");
        long myPost = createPost(user);
        long myComment = createComment(user, myPost);
        long otherPost = createPost(other);
        long otherComment = createComment(other, otherPost);

        suspend(admin, "user@suspend-write.com", 7).andExpect(status().isNoContent());

        writePost(user).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value(startsWith("정지된 회원입니다. (")));
        writeComment(user, otherPost, """
                {"content": "댓글"}
                """).andExpect(status().isForbidden());
        writeComment(user, otherPost, """
                {"content": "답글", "parentId": %d}
                """.formatted(otherComment)).andExpect(status().isForbidden());
        updatePost(user, myPost).andExpect(status().isForbidden());
        updateComment(user, myComment).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/posts/" + otherPost + "/reports").session(user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "SPAM"}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/comments/" + otherComment + "/reports").session(user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "SPAM"}
                                """))
                .andExpect(status().isForbidden());
        // 다른 회원은 영향을 받지 않는다
        writePost(other).andExpect(status().isCreated());

        unsuspend(admin, "user@suspend-write.com").andExpect(status().isNoContent());

        writePost(user).andExpect(status().isCreated());
        createComment(user, otherPost);
        updatePost(user, myPost).andExpect(status().isOk());
        updateComment(user, myComment).andExpect(status().isOk());
    }

    @Test
    void 정지_끝_시각이_지나면_다시_쓸_수_있다() throws Exception {
        MockHttpSession admin = admin("admin@suspend-expire.com");
        MockHttpSession user = signUpAndLogin("user@suspend-expire.com");
        suspend(admin, "user@suspend-expire.com", 1).andExpect(status().isNoContent());
        writePost(user).andExpect(status().isForbidden());

        jdbcTemplate.update("update member set suspended_until = ? where email = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(1)), "user@suspend-expire.com");

        long postId = createPost(user);
        long commentId = createComment(user, postId);
        updatePost(user, postId).andExpect(status().isOk());
        updateComment(user, commentId).andExpect(status().isOk());
        mockMvc.perform(get("/api/members/me").session(user))
                .andExpect(jsonPath("$.suspended").value(false))
                .andExpect(jsonPath("$.suspendedUntil").doesNotExist())
                .andExpect(jsonPath("$.suspensionReason").doesNotExist());
    }

    @Test
    void days를_빼면_영구_정지이고_다시_정지하면_끝_시각이_바뀐다() throws Exception {
        MockHttpSession admin = admin("admin@suspend-forever.com");
        MockHttpSession user = signUpAndLogin("user@suspend-forever.com");

        suspend(admin, "user@suspend-forever.com", null).andExpect(status().isNoContent());
        writePost(user).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("정지된 회원입니다. (영구 정지)"));
        mockMvc.perform(get("/api/members/me").session(user))
                .andExpect(jsonPath("$.suspended").value(true))
                .andExpect(jsonPath("$.suspendedUntil").doesNotExist())
                .andExpect(jsonPath("$.suspensionReason").value("도배"));

        suspend(admin, """
                {"email": "user@suspend-forever.com", "days": 3, "reason": "  욕설  "}
                """).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/members/me").session(user))
                .andExpect(jsonPath("$.suspended").value(true))
                .andExpect(jsonPath("$.suspendedUntil").exists())
                .andExpect(jsonPath("$.suspensionReason").value("욕설"));
        writePost(user).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(startsWith("정지된 회원입니다. (")));
    }

    @Test
    void 정지된_회원도_로그인_읽기_좋아요_스크랩_자기_글_댓글_삭제는_된다() throws Exception {
        MockHttpSession admin = admin("admin@suspend-allowed.com");
        MockHttpSession user = signUpAndLogin("user@suspend-allowed.com");
        MockHttpSession other = signUpAndLogin("other@suspend-allowed.com");
        long myPost = createPost(user);
        long myComment = createComment(user, myPost);
        long otherPost = createPost(other);
        suspend(admin, "user@suspend-allowed.com", 7).andExpect(status().isNoContent());

        // 이미 로그인한 세션도, 새 로그인도 된다
        login("user@suspend-allowed.com");
        mockMvc.perform(get("/api/posts").session(user)).andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/" + otherPost).session(user)).andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/" + otherPost + "/comments").session(user)).andExpect(status().isOk());
        mockMvc.perform(get("/api/members/me/posts").session(user)).andExpect(status().isOk());
        mockMvc.perform(post("/api/posts/" + otherPost + "/likes").session(user)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/posts/" + otherPost + "/likes").session(user)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/posts/" + otherPost + "/bookmarks").session(user)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/comments/" + myComment).session(user)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/posts/" + myPost).session(user)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/members/me").session(user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());
    }

    private void login(String email) throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk());
    }

    @Test
    void 정지와_글_작성이_겹쳐도_500이_아니다() throws Exception {
        MockHttpSession admin = admin("admin@suspend-race.com");
        MockHttpSession user = signUpAndLogin("user@suspend-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        int created = 0;
        try {
            for (int round = 0; round < 20; round++) {
                unsuspend(admin, "user@suspend-race.com").andExpect(status().isNoContent());
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> suspension = executor.submit(() -> {
                    start.await();
                    return suspend(admin, "user@suspend-race.com", 7).andReturn().getResponse().getStatus();
                });
                Future<Integer> writing = executor.submit(() -> {
                    start.await();
                    return writePost(user).andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertThat(suspension.get(10, TimeUnit.SECONDS)).as("round %d suspend", round).isEqualTo(204);
                // 정지보다 먼저 처리되면 201, 늦으면 403. 어느 쪽이든 500은 아니다.
                int writeStatus = writing.get(10, TimeUnit.SECONDS);
                assertThat(writeStatus).as("round %d write", round).isIn(201, 403);
                if (writeStatus == 201) {
                    created++;
                }
                writePost(user).andExpect(status().isForbidden());
            }
        } finally {
            executor.shutdownNow();
        }
        // 201을 받은 글만 저장되었다(403인데 저장된 글이 없다)
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from post p join member m on p.member_id = m.id where m.email = ?",
                Long.class, "user@suspend-race.com")).isEqualTo(created);
    }

    @Test
    void 정지와_해제는_보안_로그에_남는다(CapturedOutput output) throws Exception {
        MockHttpSession admin = admin("admin@suspend-log.com");
        signUpAndLogin("user@suspend-log.com");
        long adminId = memberId("admin@suspend-log.com");
        long userId = memberId("user@suspend-log.com");

        suspend(admin, "user@suspend-log.com", 7).andExpect(status().isNoContent());
        suspend(admin, "user@suspend-log.com", null).andExpect(status().isNoContent());
        unsuspend(admin, "user@suspend-log.com").andExpect(status().isNoContent());
        unsuspend(admin, "user@suspend-log.com").andExpect(status().isNoContent()); // 바뀐 것 없음: 로그 없음

        String prefix = "event=MEMBER_SUSPENDED adminId=" + adminId + " memberId=" + userId;
        assertThat(output).contains(prefix + " until=20")
                .contains(prefix + " until=PERMANENT")
                .contains("event=MEMBER_UNSUSPENDED adminId=" + adminId + " memberId=" + userId)
                .doesNotContain("도배");
        assertThat(output.getOut().split("event=MEMBER_UNSUSPENDED adminId=" + adminId + " ", -1)).hasSize(2);
    }
}
