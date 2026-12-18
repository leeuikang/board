package org.board.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * prod는 프록시가 보낸 X-Forwarded-Proto를 믿어 HTTPS 요청으로 본다(HSTS 헤더가 붙음).
 * 서블릿 컨테이너(Tomcat RemoteIpValve)를 거쳐야 하므로 실제 서버를 띄운다. DB 접속 정보는 H2로 바꿔 끼운다.
 */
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
class ProdForwardedHeadersServerTest {

    @Value("${local.server.port}")
    int port;

    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> getPosts(String forwardedProto) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/posts"));
        if (forwardedProto != null) {
            request.header("X-Forwarded-Proto", forwardedProto);
        }
        return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void 프록시가_HTTPS라고_알리면_HSTS_헤더가_붙는다() throws Exception {
        HttpResponse<String> response = getPosts("https");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Strict-Transport-Security")).isPresent();
    }

    @Test
    void 평문_HTTP_요청에는_HSTS_헤더가_붙지_않는다() throws Exception {
        assertThat(getPosts(null).headers().firstValue("Strict-Transport-Security")).isEmpty();
    }
}
