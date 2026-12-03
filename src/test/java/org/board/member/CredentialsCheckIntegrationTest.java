package org.board.member;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 10: 탈퇴·재가입·비밀번호 변경 뒤 다른 기기에 남은 세션 (세션 모드). */
@SpringBootTest
@AutoConfigureMockMvc
class CredentialsCheckIntegrationTest {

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

    private ResultActions createPost(MockHttpSession session) throws Exception {
        return mockMvc.perform(post("/api/posts").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"board": "FREE", "title": "제목", "content": "본문"}
                        """));
    }

    private long postId(ResultActions created) throws Exception {
        String body = created.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll(".*\"id\":([0-9]+).*", "$1"));
    }

    private void withdraw(MockHttpSession session) throws Exception {
        mockMvc.perform(delete("/api/members/me").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());
    }

    @Test
    void 탈퇴_후_같은_이메일로_다시_가입해도_탈퇴_전_다른_세션은_모든_인증_요청에서_401이다() throws Exception {
        signUp("again@credentials.com", "옛계정");
        MockHttpSession laptop = login("again@credentials.com", "password1");
        MockHttpSession phone = login("again@credentials.com", "password1");
        withdraw(laptop);

        signUp("again@credentials.com", "새계정");
        MockHttpSession newcomer = login("again@credentials.com", "password1");
        long newcomersPost = postId(createPost(newcomer));

        mockMvc.perform(get("/api/members/me").session(phone)).andExpect(status().isUnauthorized());
        createPost(phone).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/posts/" + newcomersPost).session(phone)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "가로채기", "content": "본문"}
                                """))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/posts/" + newcomersPost + "/likes").session(phone))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/posts/" + newcomersPost).session(phone))
                .andExpect(status().isUnauthorized());

        // 새 계정은 그대로 쓸 수 있고, 남은 세션으로 보낸 공개 요청은 비로그인으로 처리된다
        mockMvc.perform(get("/api/members/me").session(newcomer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("새계정"));
        mockMvc.perform(get("/api/posts/" + newcomersPost).session(phone))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("제목"));
    }

    @Test
    void 탈퇴_후_다른_기기_세션은_내_정보와_내_글_댓글_목록이_모두_401이다() throws Exception {
        signUp("bye@credentials.com", "닉");
        MockHttpSession laptop = login("bye@credentials.com", "password1");
        MockHttpSession phone = login("bye@credentials.com", "password1");
        withdraw(laptop);

        mockMvc.perform(get("/api/members/me").session(phone)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/posts").session(phone)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/comments").session(phone)).andExpect(status().isUnauthorized());
    }

    @Test
    void 비밀번호를_바꾸기_전에_만든_다른_세션은_401이고_새로_로그인하면_통과한다() throws Exception {
        signUp("pw@credentials.com", "닉");
        MockHttpSession laptop = login("pw@credentials.com", "password1");
        MockHttpSession phone = login("pw@credentials.com", "password1");

        mockMvc.perform(put("/api/members/me/password").session(laptop)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "newpassword2"}
                                """))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/members/me").session(phone)).andExpect(status().isUnauthorized());
        assertThat(phone.isInvalid()).as("남은 세션은 무효화된다").isTrue();

        MockHttpSession fresh = login("pw@credentials.com", "newpassword2");
        mockMvc.perform(get("/api/members/me").session(fresh)).andExpect(status().isOk());
        createPost(fresh).andExpect(status().isCreated());
    }

    @Test
    void 새_비밀번호가_72바이트를_넘으면_newPassword_메시지로_400이다() throws Exception {
        signUp("long@credentials.com", "닉");
        MockHttpSession session = login("long@credentials.com", "password1");

        mockMvc.perform(put("/api/members/me/password").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "%s"}
                                """.formatted("가".repeat(25))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("newPassword: 비밀번호가 너무 깁니다. (최대 72바이트)"));
    }
}
