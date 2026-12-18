package org.board.member;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** prod 프로필의 쿠키 설정만 확인한다. DB 접속 정보는 H2로 바꿔 끼운다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:prod-cookie",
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
class ProdSessionCookieServerTest {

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
    void prod에서는_세션_쿠키에_Secure와_SameSite_Lax가_붙는다() throws Exception {
        assertThat(post("/api/members", """
                {"email": "secure@hardening.com", "password": "password1", "nickname": "닉"}
                """).statusCode()).isEqualTo(201);

        HttpResponse<String> login = post("/api/auth/login", """
                {"email": "secure@hardening.com", "password": "password1"}
                """);

        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(login.headers().allValues("Set-Cookie"))
                .anySatisfy(cookie -> assertThat(cookie).startsWith("JSESSIONID=")
                        .contains("Secure").contains("SameSite=Lax"));
    }
}
