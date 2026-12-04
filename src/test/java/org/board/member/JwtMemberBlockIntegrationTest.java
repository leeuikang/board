package org.board.member;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * JWT 모드의 공개 목록(docs/30): 올바른 토큰이 붙으면 로그인한 요청으로 보고 차단한 회원의 글을 뺀다.
 * 잘못된·만료된 토큰은 지금처럼 무시하고 비로그인 요청으로 처리한다(401이 아니다).
 */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
class JwtMemberBlockIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    JwtEncoder jwtEncoder;

    private long signUp(String email) throws Exception {
        String body = mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "회원"}
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        return Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    private String login(String email) throws Exception {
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
    void 올바른_토큰이면_차단한_회원의_글이_빠지고_잘못된_토큰은_무시한다() throws Exception {
        signUp("me@jwt-block.com");
        long blockedId = signUp("bad@jwt-block.com");
        String me = login("me@jwt-block.com");
        String bad = login("bad@jwt-block.com");
        String body = mockMvc.perform(post("/api/posts").header(HttpHeaders.AUTHORIZATION, bad)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "jwt-block 글", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long postId = Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));
        String comment = mockMvc.perform(post("/api/posts/" + postId + "/comments")
                        .header(HttpHeaders.AUTHORIZATION, bad)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "댓글"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long commentId = Long.parseLong(comment.replaceAll(".*\"id\":(\\d+).*", "$1"));
        mockMvc.perform(post("/api/posts/" + postId + "/comments").header(HttpHeaders.AUTHORIZATION, bad)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "답글", "parentId": %d}
                                """.formatted(commentId)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/members/" + blockedId + "/block").header(HttpHeaders.AUTHORIZATION, me))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/posts").param("keyword", "jwt-block").header(HttpHeaders.AUTHORIZATION, me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/members/" + blockedId + "/posts").header(HttpHeaders.AUTHORIZATION, me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.posts.totalElements").value(0));
        mockMvc.perform(get("/api/posts/" + postId + "/comments").header(HttpHeaders.AUTHORIZATION, me))
                .andExpect(jsonPath("$.content[0].blocked").value(true))
                .andExpect(jsonPath("$.content[0].replies[0].blocked").value(true));
        mockMvc.perform(get("/api/comments/" + commentId + "/replies").header(HttpHeaders.AUTHORIZATION, me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].blocked").value(true));
        mockMvc.perform(get("/api/comments/" + commentId + "/replies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not.a.jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].blocked").value(false));

        Instant past = Instant.now().minusSeconds(3600);
        String expired = "Bearer " + jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder().subject("me@jwt-block.com").issuedAt(past.minusSeconds(60)).expiresAt(past)
                        .build())).getTokenValue();
        for (String ignored : new String[]{expired, "Bearer not.a.jwt", "Bearer "}) {
            mockMvc.perform(get("/api/posts").param("keyword", "jwt-block").header(HttpHeaders.AUTHORIZATION, ignored))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1));
        }
    }
}
