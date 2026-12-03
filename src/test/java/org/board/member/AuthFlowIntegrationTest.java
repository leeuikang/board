package org.board.member;

import org.board.global.config.JwtAuthConfig;
import org.board.member.controller.LoginHandler;
import org.board.member.controller.SessionLoginHandler;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthFlowIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    ApplicationContext context;

    private void signUp(String email, String nickname) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "%s"}
                                """.formatted(email, nickname)))
                .andExpect(status().isCreated());
        MemberFixtures.verifyEmail(jdbcTemplate, email);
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
        return Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    @Test
    void 가입_로그인_작성_소유자검사_로그아웃_전체_흐름() throws Exception {
        signUp("owner@flow.com", "주인");
        signUp("other@flow.com", "타인");
        MockHttpSession owner = login("owner@flow.com");
        MockHttpSession other = login("other@flow.com");

        // 내 정보
        mockMvc.perform(get("/api/members/me").session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("주인"));

        // 글 작성: 작성자는 로그인한 회원의 닉네임
        long postId = createPost(owner);
        mockMvc.perform(get("/api/posts/" + postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.author").value("주인"));

        // 남의 글 수정·삭제는 403
        mockMvc.perform(put("/api/posts/" + postId).session(other)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "해킹", "content": "해킹"}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/posts/" + postId).session(other))
                .andExpect(status().isForbidden());

        // 남의 댓글 수정·삭제는 403
        String comment = mockMvc.perform(post("/api/posts/" + postId + "/comments").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long commentId = Long.parseLong(comment.replaceAll(".*\"id\":(\\d+).*", "$1"));
        mockMvc.perform(delete("/api/comments/" + commentId).session(other))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/comments/" + commentId).session(owner))
                .andExpect(status().isNoContent());

        // 내 글은 수정·삭제 가능
        mockMvc.perform(put("/api/posts/" + postId).session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "새 제목", "content": "새 본문"}
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/posts/" + postId).session(owner))
                .andExpect(status().isNoContent());

        // 로그아웃하면 세션이 무효화되어 다시 401
        mockMvc.perform(post("/api/auth/logout").session(owner))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/members/me").session(owner))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 기본_세션_모드는_서명_키_없이_시작하고_JWT_빈이_없다() {
        assertThat(context.getEnvironment().getProperty("board.jwt.secret")).isNull();
        assertThat(context.getBeansOfType(JwtAuthConfig.class)).isEmpty();
        assertThat(context.getBeansOfType(JwtDecoder.class)).isEmpty();
        assertThat(context.getBean(LoginHandler.class)).isInstanceOf(SessionLoginHandler.class);
    }

    @Test
    void 로그인하지_않고_로그아웃해도_204() throws Exception {
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isNoContent());
    }

    @Test
    void 로그인_없이_글을_쓰면_401() throws Exception {
        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 이메일_중복_가입은_409() throws Exception {
        signUp("dup@flow.com", "닉");

        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "dup@flow.com", "password": "password1", "nickname": "닉2"}
                                """))
                .andExpect(status().isConflict());
    }

    @Test
    void 비밀번호가_틀리면_로그인은_401() throws Exception {
        signUp("wrong@flow.com", "닉");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "wrong@flow.com", "password": "bad-password"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("이메일 또는 비밀번호가 올바르지 않습니다."));
    }

    @Test
    void 긴_한글_비밀번호로_로그인해도_500이_아니라_401() throws Exception {
        signUp("long@flow.com", "닉");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "long@flow.com", "password": "%s"}
                                """.formatted("가".repeat(50))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 없는_이메일로_로그인해도_401() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "nobody@flow.com", "password": "password1"}
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 세션_모드에는_토큰_재발급이_없다() throws Exception {
        mockMvc.perform(post("/api/auth/refresh"))
                .andExpect(status().isNotFound());
    }
}
