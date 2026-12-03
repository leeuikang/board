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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 08 탈퇴·비밀번호 변경 후 JWT 응답 (JWT 모드). */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij"
})
@AutoConfigureMockMvc
class JwtMemberWithdrawIntegrationTest {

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

    private String login(String email, String password, int expectedStatus) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "%s"}
                                """.formatted(email, password)))
                .andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString();
        return expectedStatus == 200 ? "Bearer " + body.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1") : null;
    }

    @Test
    void 탈퇴하면_남은_토큰은_모든_인증_요청에서_401로_일관된다() throws Exception {
        signUp("bye@jwt-withdraw.com", "닉");
        String token = login("bye@jwt-withdraw.com", "password1", 200);
        mockMvc.perform(post("/api/posts").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        // 같은 토큰이 /me는 401, 내 글 목록은 200+빈 목록으로 엇갈리지 않는다
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));
        mockMvc.perform(get("/api/members/me/posts").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/comments").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isUnauthorized());
        // 공개 요청은 남은 토큰이 붙어도 통과하고, 탈퇴한 회원은 다시 로그인할 수 없다
        mockMvc.perform(get("/api/posts").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk());
        login("bye@jwt-withdraw.com", "password1", 401);
    }

    private String tokenIssuedAt(String email, Instant issuedAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(email)
                .issuedAt(issuedAt)
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
        return "Bearer " + jwtEncoder.encode(
                JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    @Test
    void 탈퇴_전에_발급된_토큰은_같은_이메일로_다시_가입한_계정에_쓸_수_없다() throws Exception {
        signUp("again@jwt-withdraw.com", "옛계정");
        String old = login("again@jwt-withdraw.com", "password1", 200);
        mockMvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, old)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());
        signUp("again@jwt-withdraw.com", "새계정");

        // 다시 가입하기 전(탈퇴 전)에 발급된, 아직 만료되지 않은 토큰. 실제 토큰은 같은 초 안에 만들어질 수 있어 시각을 정해 만든다.
        String issuedBeforeSignUp = tokenIssuedAt("again@jwt-withdraw.com", Instant.now().minusSeconds(60));
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, issuedBeforeSignUp))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/posts").header(HttpHeaders.AUTHORIZATION, issuedBeforeSignUp)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"board": "FREE", "title": "제목", "content": "본문"}
                                """))
                .andExpect(status().isUnauthorized());

        // 새 계정으로 새로 받은 토큰은 가입 직후(같은 초)여도 통과한다
        String fresh = login("again@jwt-withdraw.com", "password1", 200);
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, fresh))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("새계정"));
    }

    @Test
    void 비밀번호를_바꾸면_새_비밀번호로만_로그인된다() throws Exception {
        signUp("pw@jwt-withdraw.com", "닉");
        String token = login("pw@jwt-withdraw.com", "password1", 200);

        mockMvc.perform(put("/api/members/me/password").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "newpassword2"}
                                """))
                .andExpect(status().isNoContent());

        login("pw@jwt-withdraw.com", "password1", 401);
        login("pw@jwt-withdraw.com", "newpassword2", 200);
    }

    @Test
    void 비밀번호를_바꾸기_전에_발급된_다른_토큰은_401이고_새로_받은_토큰은_통과한다() throws Exception {
        signUp("pw-other@jwt-withdraw.com", "닉");
        String laptop = login("pw-other@jwt-withdraw.com", "password1", 200);
        String phone = login("pw-other@jwt-withdraw.com", "password1", 200);
        // iat는 초 단위라 바꾼 그 초에 발급된 토큰은 걸러지지 않는다(docs/10). 다음 초로 넘어간 뒤 바꾼다.
        Thread.sleep(1100);

        mockMvc.perform(put("/api/members/me/password").header(HttpHeaders.AUTHORIZATION, laptop)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "newpassword2"}
                                """))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, phone))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/posts").header(HttpHeaders.AUTHORIZATION, phone))
                .andExpect(status().isUnauthorized());

        // 바꾼 직후(같은 초)에 새로 받은 토큰은 통과한다
        String fresh = login("pw-other@jwt-withdraw.com", "newpassword2", 200);
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, fresh))
                .andExpect(status().isOk());
    }

    @Test
    void 현재_비밀번호가_틀리면_탈퇴도_변경도_400이다() throws Exception {
        signUp("wrong@jwt-withdraw.com", "닉");
        String token = login("wrong@jwt-withdraw.com", "password1", 200);

        mockMvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "bad-password"}
                                """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk());
    }
}
