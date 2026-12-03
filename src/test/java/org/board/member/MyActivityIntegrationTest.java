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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MyActivityIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private MockHttpSession signUpAndLogin(String email, String nickname) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "%s"}
                                """.formatted(email, nickname)))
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

    private long createPost(MockHttpSession session, String title) throws Exception {
        String body = mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "%s", "content": "본문"}
                                """.formatted(title)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll(".*\"id\":([0-9]+).*", "$1"));
    }

    private void createComment(MockHttpSession session, long postId, String content) throws Exception {
        mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "%s"}
                                """.formatted(content)))
                .andExpect(status().isCreated());
    }

    @Test
    void 로그인한_회원은_자기_글과_댓글만_최신순으로_본다() throws Exception {
        MockHttpSession me = signUpAndLogin("me@activity.com", "나");
        MockHttpSession other = signUpAndLogin("other@activity.com", "남");
        long first = createPost(me, "첫 글");
        long second = createPost(me, "둘째 글");
        long othersPost = createPost(other, "남의 글");
        createComment(me, othersPost, "남의 글에 단 댓글");
        createComment(other, first, "남이 단 댓글");
        createComment(me, second, "내 글에 단 댓글");

        mockMvc.perform(get("/api/members/me/posts").session(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].title").value("둘째 글"))
                .andExpect(jsonPath("$.content[1].title").value("첫 글"));

        mockMvc.perform(get("/api/members/me/comments").session(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].content").value("내 글에 단 댓글"))
                .andExpect(jsonPath("$.content[0].postTitle").value("둘째 글"))
                .andExpect(jsonPath("$.content[1].content").value("남의 글에 단 댓글"))
                .andExpect(jsonPath("$.content[1].postId").value(othersPost))
                .andExpect(jsonPath("$.content[1].postTitle").value("남의 글"));

        // 글이 삭제되면 그 글에 단 내 댓글도 목록에서 사라진다
        mockMvc.perform(delete("/api/posts/" + othersPost).session(other))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/members/me/comments").session(me))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void 범위를_넘는_페이지는_빈_목록이다() throws Exception {
        MockHttpSession me = signUpAndLogin("page@activity.com", "페이지");
        createPost(me, "글");

        mockMvc.perform(get("/api/members/me/posts").session(me).param("page", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void 페이지_상한에서도_500이_나지_않는다() throws Exception {
        MockHttpSession me = signUpAndLogin("max@activity.com", "상한");

        mockMvc.perform(get("/api/members/me/posts").session(me).param("page", "10000000").param("size", "100"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/members/me/comments").session(me).param("page", "10000000").param("size", "100"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/posts").param("page", "10000000").param("size", "100"))
                .andExpect(status().isOk());
    }

    @Test
    void 숫자가_아닌_page는_400이다() throws Exception {
        MockHttpSession me = signUpAndLogin("abc@activity.com", "문자");

        mockMvc.perform(get("/api/members/me/posts").session(me).param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("page: 형식이 올바르지 않습니다."));
    }

    @Test
    void 로그인_없이_요청하면_401이다() throws Exception {
        mockMvc.perform(get("/api/members/me/posts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/members/me/comments"))
                .andExpect(status().isUnauthorized());
    }
}
