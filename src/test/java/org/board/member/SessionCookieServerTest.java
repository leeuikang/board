package org.board.member;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** MockMvc는 서블릿 컨테이너의 쿠키 설정을 거치지 않으므로 실제 서버를 띄워 확인한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SessionCookieServerTest {

    @Value("${local.server.port}")
    int port;

    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> post(String path, String json) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void 세션_쿠키에_SameSite_Lax가_붙고_로컬에서는_Secure가_없다() throws Exception {
        assertThat(post("/api/members", """
                {"email": "cookie@hardening.com", "password": "password1", "nickname": "닉"}
                """).statusCode()).isEqualTo(201);

        HttpResponse<String> login = post("/api/auth/login", """
                {"email": "cookie@hardening.com", "password": "password1"}
                """);

        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(login.headers().allValues("Set-Cookie"))
                .anySatisfy(cookie -> assertThat(cookie).startsWith("JSESSIONID=").contains("SameSite=Lax")
                        .doesNotContain("Secure"));
    }
}
