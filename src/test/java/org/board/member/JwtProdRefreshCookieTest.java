package org.board.member;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** prod 프로필에서는 리프레시 토큰 쿠키에도 세션 쿠키처럼 Secure가 붙는다. DB 접속 정보는 H2로 바꿔 끼운다. */
@SpringBootTest(properties = {
        "board.auth.mode=jwt",
        "board.jwt.secret=test-only-jwt-secret-0123456789abcdefghij",
        "spring.datasource.url=jdbc:h2:mem:prod-refresh-cookie",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        // prod는 SMTP 설정이 필수다(docs/28). 시작할 때 연결하지 않으므로 아무 주소나 둔다
        "spring.mail.host=localhost",
        "spring.mail.username=test",
        "spring.mail.password=test",
        "board.mail.from=no-reply@test.com",
        "board.frontend.base-url=https://app.test.com",
        // prod는 첨부 저장 폴더가 필수다(docs/43)
        "board.attachment.dir=build/test-attachments"
})
@ActiveProfiles("prod")
@AutoConfigureMockMvc
class JwtProdRefreshCookieTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void prod에서는_리프레시_토큰_쿠키에_Secure가_붙는다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "secure@refresh.com", "password": "password1", "nickname": "닉"}
                                """))
                .andExpect(status().isCreated());

        String setCookie = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "secure@refresh.com", "password": "password1"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.SET_COOKIE);

        assertThat(setCookie).startsWith("refresh_token=").contains("Secure", "HttpOnly", "SameSite=Strict");
    }
}
