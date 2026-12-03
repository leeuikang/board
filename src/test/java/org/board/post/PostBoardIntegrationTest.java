package org.board.post;

import org.board.member.MemberFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 글 수정과 게시판(docs/23). 23 전의 클라이언트처럼 board 없이 수정해도 글은 제자리에 남는다. */
@SpringBootTest
@AutoConfigureMockMvc
class PostBoardIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private MockHttpSession signUpAndLogin(String email) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "작성자"}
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

    private int createPost(MockHttpSession session, String board) throws Exception {
        String body = mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "%s", "title": "제목", "content": "본문"}
                                """.formatted(board)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Integer.parseInt(body.replaceAll(".*\"id\":([0-9]+).*", "$1"));
    }

    @Test
    void board_없이_수정하면_제목_본문만_바뀌고_게시판은_그대로다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@post-board-it.com");
        int postId = createPost(writer, "QNA");

        mockMvc.perform(put("/api/posts/" + postId).session(writer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "새 제목", "content": "새 본문"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("새 제목"))
                .andExpect(jsonPath("$.board.code").value("QNA"));

        mockMvc.perform(get("/api/posts/" + postId))
                .andExpect(jsonPath("$.content").value("새 본문"))
                .andExpect(jsonPath("$.board.code").value("QNA"));
        mockMvc.perform(get("/api/posts").param("board", "QNA").param("size", "100"))
                .andExpect(jsonPath("$.content[*].id", hasItem(postId)));
        mockMvc.perform(get("/api/posts").param("board", "FREE").param("size", "100"))
                .andExpect(jsonPath("$.content[*].id", not(hasItem(postId))));
    }

    @Test
    void board를_주면_옮기고_공지로는_일반_회원이_옮길_수_없다() throws Exception {
        MockHttpSession writer = signUpAndLogin("mover@post-board-it.com");
        int postId = createPost(writer, "FREE");

        mockMvc.perform(put("/api/posts/" + postId).session(writer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "QNA", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.board.code").value("QNA"));
        mockMvc.perform(put("/api/posts/" + postId).session(writer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "NOTICE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/posts/" + postId)).andExpect(jsonPath("$.board.code").value("QNA"));
    }
}
