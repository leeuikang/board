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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 글 상세의 liked·bookmarked와 댓글·답글 목록의 liked(docs/44). */
@SpringBootTest
@AutoConfigureMockMvc
class MyReactionsIntegrationTest {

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

    private long memberId(String email) {
        return jdbcTemplate.queryForObject("select id from member where email = ?", Long.class, email);
    }

    private long createPost(MockHttpSession session) throws Exception {
        return idOf(mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.liked").value(false))
                .andExpect(jsonPath("$.bookmarked").value(false))
                .andReturn().getResponse().getContentAsString());
    }

    private long createComment(MockHttpSession session, long postId, Long parentId) throws Exception {
        String parent = parentId == null ? "" : ", \"parentId\": " + parentId;
        return idOf(mockMvc.perform(post("/api/posts/" + postId + "/comments").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\": \"댓글\"" + parent + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.liked").value(false))
                .andReturn().getResponse().getContentAsString());
    }

    private static long idOf(String body) {
        return Long.parseLong(body.replaceAll(".*?\"id\":([0-9]+).*", "$1"));
    }

    private void perform204(MockHttpServletRequestBuilder request, MockHttpSession session) throws Exception {
        mockMvc.perform(request.session(session)).andExpect(status().isNoContent());
    }

    private MockHttpServletRequestBuilder detail(long postId, MockHttpSession session) {
        MockHttpServletRequestBuilder request = get("/api/posts/" + postId);
        return session == null ? request : request.session(session);
    }

    @Test
    void 글_상세에_내가_좋아요_스크랩했는지가_나온다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@reaction-post.com");
        MockHttpSession liker = signUpAndLogin("liker@reaction-post.com");
        MockHttpSession other = signUpAndLogin("other@reaction-post.com");
        long postId = createPost(writer);
        perform204(post("/api/posts/" + postId + "/likes"), liker);
        perform204(post("/api/posts/" + postId + "/bookmarks"), liker);
        perform204(post("/api/posts/" + postId + "/bookmarks"), other);

        mockMvc.perform(detail(postId, liker)).andExpect(status().isOk())
                .andExpect(jsonPath("$.liked").value(true)).andExpect(jsonPath("$.bookmarked").value(true));
        mockMvc.perform(detail(postId, other)).andExpect(status().isOk())
                .andExpect(jsonPath("$.liked").value(false)).andExpect(jsonPath("$.bookmarked").value(true));
        mockMvc.perform(detail(postId, writer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.liked").value(false)).andExpect(jsonPath("$.bookmarked").value(false));
        mockMvc.perform(detail(postId, null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.liked").value(false)).andExpect(jsonPath("$.bookmarked").value(false));

        perform204(delete("/api/posts/" + postId + "/likes"), liker);
        perform204(delete("/api/posts/" + postId + "/bookmarks"), liker);
        mockMvc.perform(detail(postId, liker)).andExpect(status().isOk())
                .andExpect(jsonPath("$.liked").value(false)).andExpect(jsonPath("$.bookmarked").value(false));
    }

    @Test
    void 글_수정_응답에는_실제_값이_나온다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@reaction-edit.com");
        long postId = createPost(writer);
        perform204(post("/api/posts/" + postId + "/likes"), writer);
        perform204(post("/api/posts/" + postId + "/bookmarks"), writer);

        mockMvc.perform(put("/api/posts/" + postId).session(writer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "새 제목", "content": "본문"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.liked").value(true))
                .andExpect(jsonPath("$.bookmarked").value(true));
    }

    @Test
    void 신고로_숨긴_글을_가려_보여도_실제_값이_나온다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@reaction-hidden.com");
        MockHttpSession liker = signUpAndLogin("liker@reaction-hidden.com");
        long postId = createPost(writer);
        perform204(post("/api/posts/" + postId + "/likes"), liker);
        perform204(post("/api/posts/" + postId + "/bookmarks"), liker);
        jdbcTemplate.update("update post set hidden_at = current_timestamp where id = ?", postId);

        mockMvc.perform(detail(postId, liker)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("신고로 숨겨진 글입니다."))
                .andExpect(jsonPath("$.liked").value(true))
                .andExpect(jsonPath("$.bookmarked").value(true));
    }

    @Test
    void 댓글_답글_목록에_내가_좋아요한_것만_liked다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@reaction-comment.com");
        MockHttpSession liker = signUpAndLogin("liker@reaction-comment.com");
        long postId = createPost(writer);
        long liked = createComment(writer, postId, null);
        long notLiked = createComment(writer, postId, null);
        long likedReply = createComment(writer, postId, liked);
        long notLikedReply = createComment(writer, postId, liked);
        perform204(post("/api/comments/" + liked + "/likes"), liker);
        perform204(post("/api/comments/" + likedReply + "/likes"), liker);

        mockMvc.perform(get("/api/posts/" + postId + "/comments").session(liker))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(liked))
                .andExpect(jsonPath("$.content[0].liked").value(true))
                .andExpect(jsonPath("$.content[0].replies[0].id").value(likedReply))
                .andExpect(jsonPath("$.content[0].replies[0].liked").value(true))
                .andExpect(jsonPath("$.content[0].replies[1].id").value(notLikedReply))
                .andExpect(jsonPath("$.content[0].replies[1].liked").value(false))
                .andExpect(jsonPath("$.content[1].id").value(notLiked))
                .andExpect(jsonPath("$.content[1].liked").value(false));
        mockMvc.perform(get("/api/comments/" + liked + "/replies").session(liker))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].liked").value(true))
                .andExpect(jsonPath("$.content[1].liked").value(false));

        mockMvc.perform(get("/api/posts/" + postId + "/comments").session(writer))
                .andExpect(jsonPath("$.content[0].liked").value(false))
                .andExpect(jsonPath("$.content[0].replies[0].liked").value(false));
        mockMvc.perform(get("/api/posts/" + postId + "/comments"))
                .andExpect(jsonPath("$.content[0].liked").value(false))
                .andExpect(jsonPath("$.content[0].replies[0].liked").value(false));
        mockMvc.perform(get("/api/comments/" + liked + "/replies"))
                .andExpect(jsonPath("$.content[0].liked").value(false));
    }

    @Test
    void 댓글_수정_응답에는_실제_값이_나온다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@reaction-comment-edit.com");
        long postId = createPost(writer);
        long commentId = createComment(writer, postId, null);
        perform204(post("/api/comments/" + commentId + "/likes"), writer);

        mockMvc.perform(put("/api/comments/" + commentId).session(writer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "고친 댓글"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.liked").value(true));
    }

    @Test
    void 삭제_표시_숨김_차단으로_가려진_댓글도_실제_값이_나온다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@reaction-masked.com");
        MockHttpSession liker = signUpAndLogin("liker@reaction-masked.com");
        long postId = createPost(writer);
        long deleted = createComment(writer, postId, null);
        createComment(writer, postId, deleted); // 답글이 있어 지워도 삭제 표시로 남는다
        long hidden = createComment(writer, postId, null);
        long blocked = createComment(writer, postId, null);
        for (long id : new long[]{deleted, hidden, blocked}) {
            perform204(post("/api/comments/" + id + "/likes"), liker);
        }
        perform204(delete("/api/comments/" + deleted), writer);
        jdbcTemplate.update("update comment set hidden_at = current_timestamp where id = ?", hidden);

        mockMvc.perform(get("/api/posts/" + postId + "/comments").session(liker))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].deleted").value(true))
                .andExpect(jsonPath("$.content[0].liked").value(true))
                .andExpect(jsonPath("$.content[1].hidden").value(true))
                .andExpect(jsonPath("$.content[1].content").value("신고로 숨겨진 댓글입니다."))
                .andExpect(jsonPath("$.content[1].liked").value(true));

        perform204(post("/api/members/" + memberId("writer@reaction-masked.com") + "/block"), liker);
        mockMvc.perform(get("/api/posts/" + postId + "/comments").session(liker))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[2].blocked").value(true))
                .andExpect(jsonPath("$.content[2].liked").value(true));
    }
}
