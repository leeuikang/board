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
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
class JwtAuthFlowIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    JwtEncoder jwtEncoder;

    private void signUp(String email, String nickname) throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "%s"}
                                """.formatted(email, nickname)))
                .andExpect(status().isCreated());
        MemberFixtures.verifyEmail(jdbcTemplate, email);
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.member.email").value(email))
                // 세션 쿠키는 없고 리프레시 토큰 쿠키만 내려간다(docs/12)
                .andExpect(header().stringValues(HttpHeaders.SET_COOKIE,
                        everyItem(startsWith("refresh_token="))))
                .andReturn().getResponse().getContentAsString();
        return body.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    @Test
    void 토큰으로_내정보_작성_소유자검사가_동작한다() throws Exception {
        signUp("owner@jwt.com", "주인");
        signUp("other@jwt.com", "타인");
        String owner = login("owner@jwt.com");
        String other = login("other@jwt.com");

        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("주인"));

        String created = mockMvc.perform(post("/api/posts").header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.author").value("주인"))
                .andReturn().getResponse().getContentAsString();
        long postId = Long.parseLong(created.replaceAll(".*\"id\":(\\d+).*", "$1"));

        mockMvc.perform(delete("/api/posts/" + postId).header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("권한이 없습니다."));
        mockMvc.perform(delete("/api/posts/" + postId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isNoContent());
    }

    @Test
    void 토큰_없이_글을_쓰면_401() throws Exception {
        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));
    }

    @Test
    void 위조된_토큰이면_401_JSON() throws Exception {
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer("not.a.jwt")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));
    }

    @Test
    void 만료된_토큰이면_401() throws Exception {
        signUp("expired@jwt.com", "만료");
        Instant past = Instant.now().minusSeconds(3600);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject("expired@jwt.com")
                .issuedAt(past.minusSeconds(60))
                .expiresAt(past)
                .build();
        String expired = jwtEncoder.encode(
                JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();

        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(expired)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 다른_키로_서명한_토큰이면_401() throws Exception {
        signUp("forged@jwt.com", "위조");
        JwtEncoder otherKeyEncoder = new NimbusJwtEncoder(new ImmutableSecret<>(new SecretKeySpec(
                "another-secret-key-with-at-least-32-bytes!!".getBytes(StandardCharsets.UTF_8), "HmacSHA256")));
        String forged = otherKeyEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder().subject("forged@jwt.com").expiresAt(Instant.now().plusSeconds(3600)).build()))
                .getTokenValue();

        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(forged)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 글_수정_이력은_공개_GET이_아니라_잘못된_토큰이면_401이다() throws Exception {
        signUp("revision@jwt.com", "이력");
        String token = login("revision@jwt.com");
        String created = mockMvc.perform(post("/api/posts").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long postId = Long.parseLong(created.replaceAll(".*\"id\":(\\d+).*", "$1"));

        mockMvc.perform(get("/api/posts/" + postId + "/revisions").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/" + postId + "/revisions").header(HttpHeaders.AUTHORIZATION, bearer("not.a.jwt")))
                .andExpect(status().isUnauthorized());
        // 같은 글의 상세는 공개라 잘못된 토큰을 무시한다
        mockMvc.perform(get("/api/posts/" + postId).header(HttpHeaders.AUTHORIZATION, bearer("not.a.jwt")))
                .andExpect(status().isOk());
    }

    @Test
    void 공개_요청은_잘못된_토큰이_붙어도_통과한다() throws Exception {
        signUp("relogin@jwt.com", "재로그인");

        mockMvc.perform(get("/api/posts").header(HttpHeaders.AUTHORIZATION, bearer("not.a.jwt")))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/auth/login").header(HttpHeaders.AUTHORIZATION, bearer("not.a.jwt"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "relogin@jwt.com", "password": "password1"}
                                """))
                .andExpect(status().isOk());
    }

    @Test
    void 토큰_없이_로그아웃해도_204() throws Exception {
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isNoContent());
    }

    @Test
    void 로그아웃은_204() throws Exception {
        signUp("logout@jwt.com", "로그아웃");
        String token = login("logout@jwt.com");

        mockMvc.perform(post("/api/auth/logout").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNoContent());
    }

    @Test
    void 비밀번호가_틀리면_401() throws Exception {
        signUp("wrong@jwt.com", "닉");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "wrong@jwt.com", "password": "bad-password"}
                                """))
                .andExpect(status().isUnauthorized());
    }
}
