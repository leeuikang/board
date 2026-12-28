package org.board.global.config;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * 구글·카카오를 흉내 내는 서버(docs/56). 설정은 실제 값에서 토큰·공개키 주소만 바꾸므로 대상·발급자·scope 확인은 실제와 같다.
 * 토큰 주소는 클라이언트 비밀 값과 PKCE를 확인하고, 서명한 ID 토큰을 준다.
 */
public class FakeSocialProvider {

    public static final String ACCESS_TOKEN = "provider-access-token";

    @TestConfiguration
    public static class Config {

        @Bean(destroyMethod = "stop")
        FakeSocialProvider fakeSocialProvider() throws Exception {
            return new FakeSocialProvider();
        }

        @Bean
        @Primary
        ClientRegistrationRepository fakeRegistrations(FakeSocialProvider provider) {
            Map<String, ClientRegistration> registrations = Map.of(
                    "google", provider.redirect(SocialLoginConfig.google("google-id", "secret")),
                    "kakao", provider.redirect(SocialLoginConfig.kakao("kakao-id", "secret")));
            return registrations::get;
        }
    }

    private record Grant(String challenge, JWTClaimsSet claims, boolean wrongKey) {
    }

    private final HttpServer server;
    private final RSAKey key = new RSAKeyGenerator(2048).keyID("k1").generate();
    private final RSAKey otherKey = new RSAKeyGenerator(2048).keyID("k1").generate();
    private final Map<String, Grant> grants = new ConcurrentHashMap<>();

    FakeSocialProvider() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/token", this::token);
        server.createContext("/jwks", ex -> respond(ex, 200, new JWKSet(key.toPublicJWK()).toString()));
        server.start();
    }

    void stop() {
        server.stop(0);
    }

    private ClientRegistration redirect(ClientRegistration real) {
        String base = "http://localhost:" + server.getAddress().getPort();
        return ClientRegistration.withClientRegistration(real).tokenUri(base + "/token").jwkSetUri(base + "/jwks").build();
    }

    /** 제공자 화면에서 동의한 것처럼 인가 코드를 만든다. authorizeUrl은 시작 요청의 Location이다. email이 null이면 주지 않는다. */
    public String approve(String authorizeUrl, String subject, String email) {
        return approve(authorizeUrl, subject, email, claims -> { }, false);
    }

    public String approve(String authorizeUrl, String subject, String email, Consumer<JWTClaimsSet.Builder> change,
                          boolean wrongKey) {
        boolean google = authorizeUrl.startsWith("https://accounts.google.com/");
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(google ? "https://accounts.google.com" : "https://kauth.kakao.com")
                .audience(param(authorizeUrl, "client_id"))
                .subject(subject)
                .claim("nonce", param(authorizeUrl, "nonce"))
                .issueTime(new Date())
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
        if (email != null) {
            claims.claim("email", email);
            if (google) {
                claims.claim("email_verified", true);
            }
        }
        change.accept(claims);
        String code = "code-" + UUID.randomUUID();
        grants.put(code, new Grant(param(authorizeUrl, "code_challenge"), claims.build(), wrongKey));
        return code;
    }

    /** 주소의 쿼리 값. 없으면 null. */
    public static String param(String url, String name) {
        String value = UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst(name);
        return value == null ? null : URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private void token(HttpExchange exchange) throws IOException {
        String form = "http://form?" + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Grant grant = grants.remove(String.valueOf(param(form, "code"))); // 코드는 한 번만
        if (grant == null || !"secret".equals(param(form, "client_secret"))
                || !challenge(String.valueOf(param(form, "code_verifier"))).equals(grant.challenge())) {
            respond(exchange, 400, "{\"error\":\"invalid_grant\"}");
            return;
        }
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), grant.claims());
            jwt.sign(new RSASSASigner(grant.wrongKey() ? otherKey : key));
            respond(exchange, 200, """
                    {"access_token": "%s", "token_type": "bearer", "expires_in": 3600, "id_token": "%s"}
                    """.formatted(ACCESS_TOKEN, jwt.serialize()));
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    private static String challenge(String verifier) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void respond(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
