package org.board.post;

import com.jayway.jsonpath.JsonPath;
import org.board.member.MemberFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 글 수정 여부 표시(docs/49): 글 응답의 editedAt. 목록의 editedAt은 PostEditedServiceTest에서 본다. */
@SpringBootTest
@AutoConfigureMockMvc
class PostEditedIntegrationTest {

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'};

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

    private long createPost(MockHttpSession session) throws Exception {
        String body = mockMvc.perform(post("/api/posts").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.editedAt").value((Object) null))
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private ResultActions edit(MockHttpSession session, long postId, String json) throws Exception {
        return mockMvc.perform(put("/api/posts/" + postId).session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private Timestamp editedAt(long postId) {
        return jdbcTemplate.queryForObject("select edited_at from post where id = ?", Timestamp.class, postId);
    }

    private Timestamp updatedAt(long postId) {
        return jdbcTemplate.queryForObject("select updated_at from post where id = ?", Timestamp.class, postId);
    }

    private Timestamp lastRevisionAt(long postId) {
        return jdbcTemplate.queryForObject("select max(created_at) from post_revision where post_id = ?",
                Timestamp.class, postId);
    }

    @Test
    void 제목이나_본문을_고치면_editedAt이_이력_시각으로_채워지고_다시_고치면_바뀐다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@edited-set.com");
        long postId = createPost(writer);

        edit(writer, postId, """
                {"title": "고친 제목", "content": "본문"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.editedAt").isNotEmpty());
        Timestamp first = editedAt(postId);
        assertThat(first).isNotNull().isEqualTo(lastRevisionAt(postId));

        Thread.sleep(5); // 시각이 달라지도록
        edit(writer, postId, """
                {"title": "고친 제목", "content": "고친 본문"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.editedAt").isNotEmpty());
        Timestamp second = editedAt(postId);
        assertThat(second).isAfter(first).isEqualTo(lastRevisionAt(postId));

        // 상세(로그인하지 않은 사람)는 저장된 editedAt을 보여 준다. 수정 응답은 updatedAt처럼 메모리의 값이라 정밀도가 다를 수 있다
        String body = mockMvc.perform(get("/api/posts/" + postId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(LocalDateTime.parse(JsonPath.read(body, "$.editedAt"))).isEqualTo(second.toLocalDateTime());
    }

    @Test
    void 같은_값으로_고치거나_게시판만_옮기거나_첨부만_바꾸면_editedAt은_그대로다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@edited-keep.com");
        long fresh = createPost(writer);

        // 고친 적 없는 글: 그대로 null
        edit(writer, fresh, """
                {"title": "제목", "content": "본문"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.editedAt").value((Object) null));
        Timestamp before = updatedAt(fresh);
        Thread.sleep(5);
        edit(writer, fresh, """
                {"board": "QNA", "title": "제목", "content": "본문"}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.board.code").value("QNA"))
                .andExpect(jsonPath("$.editedAt").value((Object) null));
        assertThat(updatedAt(fresh)).isAfter(before); // updatedAt은 지금처럼 게시판 이동에 바뀐다

        // 고친 적 있는 글: 고친 시각이 그대로
        long postId = createPost(writer);
        edit(writer, postId, """
                {"title": "고친 제목", "content": "본문"}
                """).andExpect(status().isOk());
        Timestamp edited = editedAt(postId);
        edit(writer, postId, """
                {"title": "고친 제목", "content": "본문"}
                """).andExpect(status().isOk());
        edit(writer, postId, """
                {"board": "QNA", "title": "고친 제목", "content": "본문"}
                """).andExpect(status().isOk());
        String upload = mockMvc.perform(multipart("/api/attachments")
                        .file(new MockMultipartFile("file", "cat.png", "image/png", PNG)).session(writer))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long attachmentId = ((Number) JsonPath.read(upload, "$.id")).longValue();
        edit(writer, postId, """
                {"title": "고친 제목", "content": "본문", "attachmentIds": [%d]}
                """.formatted(attachmentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments[0].id").value(attachmentId));

        assertThat(editedAt(postId)).isEqualTo(edited);
    }

    @Test
    void 임시_글을_게시한_응답은_editedAt이_null이다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@edited-draft.com");
        String draft = mockMvc.perform(post("/api/drafts").session(writer).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "임시 제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long draftId = ((Number) JsonPath.read(draft, "$.id")).longValue();

        mockMvc.perform(post("/api/drafts/" + draftId + "/publish").session(writer))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.editedAt").value((Object) null));
    }

    @Test
    void 숨긴_글도_다른_사람에게_editedAt을_그대로_보여_준다() throws Exception {
        MockHttpSession writer = signUpAndLogin("writer@edited-hidden.com");
        long postId = createPost(writer);
        edit(writer, postId, """
                {"title": "고친 제목", "content": "본문"}
                """).andExpect(status().isOk());
        jdbcTemplate.update("update post set hidden_at = current_timestamp where id = ?", postId);

        String body = mockMvc.perform(get("/api/posts/" + postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(true))
                .andExpect(jsonPath("$.title").value("신고로 숨겨진 글입니다."))
                .andReturn().getResponse().getContentAsString();
        assertThat(LocalDateTime.parse(JsonPath.read(body, "$.editedAt"))).isEqualTo(editedAt(postId).toLocalDateTime());
    }
}
