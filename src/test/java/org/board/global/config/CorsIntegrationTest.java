package org.board.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "board.cors.allowed-origins=https://app.example.com, https://example.com")
@AutoConfigureMockMvc
class CorsIntegrationTest {

    private static final String ALLOWED = "https://app.example.com";

    @Autowired
    MockMvc mockMvc;

    @Test
    void 허용한_출처의_사전_요청은_로그인이_필요한_경로여도_통과하고_CORS_헤더가_붙는다() throws Exception {
        mockMvc.perform(options("/api/members/me")
                        .header(HttpHeaders.ORIGIN, ALLOWED)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PATCH")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
    }

    @Test
    void 허용한_출처의_실제_요청에_CORS_헤더가_붙는다() throws Exception {
        mockMvc.perform(get("/api/posts").header(HttpHeaders.ORIGIN, "https://example.com"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://example.com"));
    }

    @Test
    void 허용하지_않은_출처에는_CORS_헤더가_붙지_않는다() throws Exception {
        mockMvc.perform(options("/api/posts")
                        .header(HttpHeaders.ORIGIN, "https://evil.example.org")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        mockMvc.perform(get("/api/posts").header(HttpHeaders.ORIGIN, "https://evil.example.org"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void 별표는_허용_출처로_쓸_수_없다() {
        assertThatThrownBy(() -> SecurityConfig.corsConfigurationSource(List.of("https://app.example.com", "*")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("board.cors.allowed-origins");
    }
}
