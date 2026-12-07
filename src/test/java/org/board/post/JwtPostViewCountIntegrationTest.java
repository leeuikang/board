package org.board.post;

import org.board.member.MemberFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** JWT 모드의 조회수 중복 방지(docs/31): 공개 상세에 붙은 올바른 토큰을 읽어 회원으로 센다(IP는 보지 않는다). */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
class JwtPostViewCountIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private String signUpAndLogin(String email) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "회원"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + body.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");
    }

    @Test
    void 토큰이_붙은_조회는_회원으로_센다() throws Exception {
        String writer = signUpAndLogin("writer@jwt-view.com");
        String reader = signUpAndLogin("reader@jwt-view.com");
        String body = mockMvc.perform(post("/api/posts").header(HttpHeaders.AUTHORIZATION, writer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long postId = Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));

        // 작성자 본인은 세지 않는다 = 회원으로 알아봤다
        mockMvc.perform(get("/api/posts/" + postId).header(HttpHeaders.AUTHORIZATION, writer))
                .andExpect(jsonPath("$.viewCount").value(0));
        mockMvc.perform(get("/api/posts/" + postId).header(HttpHeaders.AUTHORIZATION, reader))
                .andExpect(jsonPath("$.viewCount").value(1));
        mockMvc.perform(get("/api/posts/" + postId).header(HttpHeaders.AUTHORIZATION, reader))
                .andExpect(status().isOk()).andExpect(jsonPath("$.viewCount").value(1));
        // 같은 IP(127.0.0.1)라도 비로그인은 따로 센다
        mockMvc.perform(get("/api/posts/" + postId)).andExpect(jsonPath("$.viewCount").value(2));
    }
}
