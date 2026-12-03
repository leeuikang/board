package org.board.member;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 08 회원 정보 수정·탈퇴 (세션 모드). */
@SpringBootTest
@AutoConfigureMockMvc
class MemberUpdateIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private void signUp(String email, String nickname) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "%s"}
                                """.formatted(email, nickname)))
                .andExpect(status().isCreated());
        MemberFixtures.verifyEmail(jdbcTemplate, email);
    }

    private MockHttpSession login(String email, String password) throws Exception {
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    private void loginFails(String email, String password) throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "%s"}
                                """.formatted(email, password)))
                .andExpect(status().isUnauthorized());
    }

    private long createPost(MockHttpSession session) throws Exception {
        String body = mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    private long createComment(MockHttpSession session, long postId) throws Exception {
        String body = mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
    }

    private void like(MockHttpSession session, long postId) throws Exception {
        mockMvc.perform(post("/api/posts/" + postId + "/likes").session(session))
                .andExpect(status().is2xxSuccessful());
    }

    private void withdraw(MockHttpSession session, String password, int expectedStatus) throws Exception {
        mockMvc.perform(delete("/api/members/me").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "%s"}
                                """.formatted(password)))
                .andExpect(status().is(expectedStatus));
    }

    @Test
    void 닉네임을_수정하면_내_정보와_글_작성자에_반영된다() throws Exception {
        signUp("nick@update.com", "옛닉");
        MockHttpSession session = login("nick@update.com", "password1");
        long postId = createPost(session);

        mockMvc.perform(patch("/api/members/me").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nickname": "새닉"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("새닉"));

        mockMvc.perform(get("/api/members/me").session(session))
                .andExpect(jsonPath("$.nickname").value("새닉"));
        mockMvc.perform(get("/api/posts/" + postId))
                .andExpect(jsonPath("$.author").value("새닉"));
    }

    @Test
    void 비밀번호를_바꾸면_세션이_끊기고_새_비밀번호로만_로그인된다() throws Exception {
        signUp("pw@update.com", "닉");
        MockHttpSession session = login("pw@update.com", "password1");

        mockMvc.perform(put("/api/members/me/password").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "newpassword2"}
                                """))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/members/me").session(session)).andExpect(status().isUnauthorized());
        loginFails("pw@update.com", "password1");
        login("pw@update.com", "newpassword2");
    }

    @Test
    void 현재_비밀번호가_틀리면_400이고_비밀번호도_세션도_그대로다() throws Exception {
        signUp("pwwrong@update.com", "닉");
        MockHttpSession session = login("pwwrong@update.com", "password1");

        mockMvc.perform(put("/api/members/me/password").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "bad-password", "newPassword": "newpassword2"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("현재 비밀번호가 올바르지 않습니다."));

        mockMvc.perform(get("/api/members/me").session(session)).andExpect(status().isOk());
        login("pwwrong@update.com", "password1");
    }

    @Test
    void 긴_한글_현재_비밀번호도_500이_아니라_400이다() throws Exception {
        signUp("long@update.com", "닉");
        MockHttpSession session = login("long@update.com", "password1");

        mockMvc.perform(put("/api/members/me/password").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "%s", "newPassword": "newpassword2"}
                                """.formatted("가".repeat(50))))
                .andExpect(status().isBadRequest());
        withdraw(session, "가".repeat(50), 400);
    }

    @Test
    void 탈퇴하면_글_댓글은_남고_작성자는_탈퇴한_회원이며_본인_좋아요만_지워진다() throws Exception {
        signUp("leaver@update.com", "떠날사람");
        signUp("stayer@update.com", "남은사람");
        MockHttpSession leaver = login("leaver@update.com", "password1");
        MockHttpSession stayer = login("stayer@update.com", "password1");
        long leaversPost = createPost(leaver);
        long staysPost = createPost(stayer);
        long staysComment = createComment(stayer, leaversPost);
        createComment(leaver, staysPost);
        like(leaver, staysPost);
        like(stayer, staysPost);
        like(leaver, leaversPost);

        withdraw(leaver, "password1", 204);

        // 글·댓글은 남고 작성자만 바뀐다. 남의 댓글은 그대로다.
        mockMvc.perform(get("/api/posts/" + leaversPost))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.author").value("탈퇴한 회원"));
        mockMvc.perform(get("/api/posts/" + leaversPost + "/comments"))
                .andExpect(jsonPath("$.content[0].id").value(staysComment))
                .andExpect(jsonPath("$.content[0].author").value("남은사람"));
        mockMvc.perform(get("/api/posts/" + staysPost + "/comments"))
                .andExpect(jsonPath("$.content[0].author").value("탈퇴한 회원"));
        // 본인 좋아요는 지워지고 남의 좋아요는 남는다
        mockMvc.perform(get("/api/posts/" + staysPost)).andExpect(jsonPath("$.likeCount").value(1));
        mockMvc.perform(get("/api/posts/" + leaversPost)).andExpect(jsonPath("$.likeCount").value(0));
    }

    @Test
    void 탈퇴하면_세션이_끊기고_같은_이메일과_비밀번호로_로그인할_수_없다() throws Exception {
        signUp("bye@update.com", "닉");
        MockHttpSession session = login("bye@update.com", "password1");

        withdraw(session, "password1", 204);

        mockMvc.perform(get("/api/members/me").session(session)).andExpect(status().isUnauthorized());
        loginFails("bye@update.com", "password1");
    }

    @Test
    void 탈퇴한_이메일로_다시_가입할_수_있고_새_계정은_옛_글과_섞이지_않는다() throws Exception {
        signUp("again@update.com", "옛계정");
        MockHttpSession old = login("again@update.com", "password1");
        long oldPost = createPost(old);
        withdraw(old, "password1", 204);

        signUp("again@update.com", "새계정");
        MockHttpSession fresh = login("again@update.com", "password1");

        mockMvc.perform(get("/api/members/me/posts").session(fresh))
                .andExpect(jsonPath("$.content").isEmpty());
        mockMvc.perform(delete("/api/posts/" + oldPost).session(fresh))
                .andExpect(status().isForbidden());
    }

    @Test
    void 탈퇴할_때_비밀번호가_틀리면_400이고_아무것도_바뀌지_않는다() throws Exception {
        signUp("stay@update.com", "닉");
        MockHttpSession session = login("stay@update.com", "password1");
        long postId = createPost(session);
        like(session, postId);

        withdraw(session, "bad-password", 400);

        mockMvc.perform(get("/api/members/me").session(session)).andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/" + postId))
                .andExpect(jsonPath("$.author").value("닉"))
                .andExpect(jsonPath("$.likeCount").value(1));
    }

    @Test
    void 탈퇴_본문이_없으면_400이다() throws Exception {
        signUp("nobody@update.com", "닉");
        MockHttpSession session = login("nobody@update.com", "password1");

        mockMvc.perform(delete("/api/members/me").session(session))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me").session(session)).andExpect(status().isOk());
    }

    @Test
    void 로그인_없이_수정_비밀번호변경_탈퇴는_401이다() throws Exception {
        mockMvc.perform(patch("/api/members/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nickname": "새닉"}
                                """))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/members/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "newpassword2"}
                                """))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/members/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isUnauthorized());
    }
}
