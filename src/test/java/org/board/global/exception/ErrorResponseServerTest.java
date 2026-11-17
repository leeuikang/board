package org.board.global.exception;

import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MockMvc는 /error 포워드를 흉내 내지 않으므로, 실제 서버를 띄워 비로그인 사용자가 받는 오류 응답을 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ErrorResponseServerTest {

    @Value("${local.server.port}")
    int port;

    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    @Test
    void 비로그인_가입_요청의_ContentType_오류는_401이_아니라_415() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/members"))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString("hi")));

        assertThat(response.statusCode()).isEqualTo(415);
        assertThat(response.body()).contains("\"status\":415");
    }

    @Test
    void 비로그인_조회에서_JSON을_받지_않으면_401이_아니라_406() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/posts"))
                .header("Accept", "application/xml")
                .GET());

        assertThat(response.statusCode()).isEqualTo(406);
    }

    @Test
    void 비로그인_사용자도_error_포워드된_오류의_원래_상태코드를_받는다() throws Exception {
        // 공개 경로(GET /api/posts/**)에서 sendError로 서블릿 컨테이너의 /error 포워드를 일으킨다
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/posts/test-send-error")).GET());

        assertThat(response.statusCode()).isEqualTo(503);
    }

    @Test
    void error_포워드를_허용해도_보호된_경로는_비로그인이면_401() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/members/me")).GET());

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body()).contains("로그인이 필요합니다.");
    }

    @TestConfiguration
    static class SendErrorConfig {

        @Bean
        SendErrorController sendErrorController() {
            return new SendErrorController();
        }
    }

    @RestController
    static class SendErrorController {

        @GetMapping("/api/posts/test-send-error")
        void sendError(HttpServletResponse response) throws IOException {
            response.sendError(503);
        }
    }
}
