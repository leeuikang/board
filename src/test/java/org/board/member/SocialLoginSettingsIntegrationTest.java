package org.board.member;

import org.board.global.config.FakeSocialProvider;
import org.board.global.mail.RecordingMailer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.board.global.config.FakeSocialProvider.param;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 소셜 로그인(docs/56)의 설정: 켜지 않은 제공자는 404, 닉네임을 기다리는 시간. */
class SocialLoginSettingsIntegrationTest {

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    class 기본_설정 {

        @Autowired
        MockMvc mockMvc;

        @Test
        void 클라이언트_id가_없으면_앱은_시작되고_제공자는_404다() throws Exception {
            mockMvc.perform(get("/api/auth/oauth2/google")).andExpect(status().isNotFound());
            mockMvc.perform(get("/api/auth/oauth2/google").param("link", "x")).andExpect(status().isNotFound());
            mockMvc.perform(get("/api/auth/oauth2/kakao")).andExpect(status().isNotFound());
        }
    }

    @Nested
    @SpringBootTest(properties = "board.social-login.kakao.client-id=my-kakao-id")
    @AutoConfigureMockMvc
    class 하나만_켬 {

        @Autowired
        MockMvc mockMvc;
        @Autowired
        JdbcTemplate jdbcTemplate;

        @Test
        void 클라이언트_id가_있는_제공자만_켜진다() throws Exception {
            String url = mockMvc.perform(get("/api/auth/oauth2/kakao")).andExpect(status().isFound())
                    .andReturn().getResponse().getRedirectedUrl();
            assertThat(url).startsWith("https://kauth.kakao.com/oauth/authorize?").contains("client_id=my-kakao-id");
            mockMvc.perform(get("/api/auth/oauth2/google")).andExpect(status().isNotFound());
        }

        @Test
        void 끈_제공자는_연결할_수_없지만_남은_연결은_해제할_수_있다() throws Exception {
            String body = """
                    {"email": "off@my.com", "password": "password1", "nickname": "닉"}
                    """;
            mockMvc.perform(post("/api/members").contentType(MediaType.APPLICATION_JSON).content(body));
            MockHttpSession session = (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getRequest().getSession();

            mockMvc.perform(post("/api/members/me/social-accounts/google").session(session)
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());

            jdbcTemplate.update("insert into social_account (created_at, updated_at, member_id, provider, subject) "
                    + "select current_timestamp, current_timestamp, id, 'GOOGLE', 'g-off' from member where email = 'off@my.com'");
            mockMvc.perform(delete("/api/members/me/social-accounts/google").session(session))
                    .andExpect(status().isNoContent());
        }
    }

    @Nested
    @SpringBootTest(properties = "board.social-login.sign-up-ttl=0s")
    @AutoConfigureMockMvc
    @Import({RecordingMailer.Config.class, FakeSocialProvider.Config.class})
    class 가입_대기_시간 {

        @Autowired
        MockMvc mockMvc;
        @Autowired
        FakeSocialProvider provider;

        @Test
        void 시간이_지나면_가입을_마칠_수_없다() throws Exception {
            MockHttpSession session = new MockHttpSession();
            String url = mockMvc.perform(get("/api/auth/oauth2/google").session(session))
                    .andReturn().getResponse().getRedirectedUrl();
            mockMvc.perform(get("/api/auth/oauth2/google/callback").session(session)
                    .param("code", provider.approve(url, "s-1", "slow@g.com")).param("state", param(url, "state")));

            mockMvc.perform(post("/api/auth/oauth2/sign-up").session(session).contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"nickname": "닉"}
                            """)).andExpect(status().isBadRequest());
        }
    }
}
