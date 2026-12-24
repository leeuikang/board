package org.board.attachment;

import org.board.member.MemberFixtures;
import org.board.member.service.WriteRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

/**
 * 실제 서버의 multipart 처리(docs/42). MockMvc는 spring.servlet.multipart의 크기 설정을 거치지 않는다.
 * 빨리 돌도록 한도를 1KB로 줄인다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.servlet.multipart.max-file-size=1KB",
        "spring.servlet.multipart.max-request-size=2KB"
})
class AttachmentUploadServerTest {

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    static final String BOUNDARY = "attachment-test-boundary";

    @Value("${local.server.port}")
    int port;

    @Value("${board.attachment.dir}")
    String dir;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    WriteRateLimiter writeRateLimiter;

    private final HttpClient client = HttpClient.newHttpClient();

    private String sessionCookie;

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private HttpResponse<String> postJson(String path, String json) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @BeforeEach
    void login() throws Exception {
        String email = "uploader" + System.nanoTime() + "@attach-server.com";
        assertThat(postJson("/api/members", """
                {"email": "%s", "password": "password1", "nickname": "회원"}
                """.formatted(email)).statusCode()).isEqualTo(201);
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        HttpResponse<String> login = postJson("/api/auth/login", """
                {"email": "%s", "password": "password1"}
                """.formatted(email));
        sessionCookie = login.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    }

    private HttpResponse<String> upload(byte[] file) throws Exception {
        return send("POST", "/api/attachments", file);
    }

    private HttpResponse<String> send(String method, String path, byte[] file) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"cat.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(file);
        body.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return client.send(HttpRequest.newBuilder(uri(path))
                .header("Cookie", sessionCookie)
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .method(method, HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private List<Path> storedFiles() throws Exception {
        try (Stream<Path> files = Files.list(Path.of(dir))) {
            return files.toList();
        }
    }

    @Test
    void multipart_설정의_크기를_넘으면_413() throws Exception {
        HttpResponse<String> response = upload(Arrays.copyOf(PNG, 1500));

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("\"status\":413").contains("file: 파일이 너무 큽니다.");
        assertThat(upload(PNG).statusCode()).as("한도 안이면 올라간다").isEqualTo(201);
    }

    @Test
    void 디스크에_쓴_뒤_트랜잭션이_실패하면_쓴_파일을_지운다() throws Exception {
        List<Path> before = storedFiles();
        doThrow(new IllegalStateException("테스트: 저장 실패"))
                .when(writeRateLimiter).record(eq(WriteRateLimiter.Target.ATTACHMENT), any());

        HttpResponse<String> response = upload(PNG);

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(storedFiles()).containsExactlyInAnyOrderElementsOf(before);
    }

    @Test
    void 프로필_이미지를_바꾸다_실패하면_이전_파일이_남고_새_파일은_지운다() throws Exception { // docs/53
        assertThat(send("PUT", "/api/members/me/profile-image", PNG).statusCode()).isEqualTo(200);
        List<Path> before = storedFiles();
        doThrow(new IllegalStateException("테스트: 저장 실패"))
                .when(writeRateLimiter).record(eq(WriteRateLimiter.Target.ATTACHMENT), any());

        HttpResponse<String> response = send("PUT", "/api/members/me/profile-image", PNG);

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(storedFiles()).containsExactlyInAnyOrderElementsOf(before);
    }
}
