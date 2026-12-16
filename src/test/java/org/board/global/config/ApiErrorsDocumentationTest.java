package org.board.global.config;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.board.global.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** API 문서의 오류 응답(docs/19): 컨트롤러의 @ApiErrors와 자동으로 더하는 401·400이 문서에 맞게 나온다. */
@SpringBootTest
@AutoConfigureMockMvc
class ApiErrorsDocumentationTest {

    /** 어느 API에서나 드물게 나와 API마다 적지 않고 문서 설명에 한 번 적는 오류. */
    private static final Set<ErrorCode> COMMON = Set.of(ErrorCode.ALREADY_DELETED);

    @Autowired
    MockMvc mockMvc;

    DocumentContext doc;

    @BeforeEach
    void setUp() throws Exception {
        doc = JsonPath.parse(mockMvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString());
    }

    /** "METHOD path" → 상태 코드 → 예시 이름 → 응답 본문. */
    private void forEachErrorExample(BiConsumer<String, Map<String, Map<String, Map<String, Object>>>> action) {
        Map<String, Map<String, Map<String, Object>>> paths = doc.read("$.paths");
        paths.forEach((path, ops) -> ops.forEach((method, op) -> {
            @SuppressWarnings("unchecked")
            Map<String, Map<String, Object>> responses = (Map<String, Map<String, Object>>) op.get("responses");
            Map<String, Map<String, Map<String, Object>>> examplesByStatus = new java.util.TreeMap<>();
            responses.forEach((status, response) -> {
                if (status.startsWith("4")) {
                    examplesByStatus.put(status, examples(response));
                }
            });
            action.accept(method.toUpperCase() + " " + path, examplesByStatus);
        }));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, Object>> examples(Map<String, Object> response) {
        Map<String, Object> content = (Map<String, Object>) response.get("content");
        Map<String, Object> json = (Map<String, Object>) content.get("application/json");
        Map<String, Map<String, Object>> examples = (Map<String, Map<String, Object>>) json.get("examples");
        Map<String, Map<String, Object>> bodies = new java.util.LinkedHashMap<>();
        examples.forEach((name, example) -> bodies.put(name, (Map<String, Object>) example.get("value")));
        return bodies;
    }

    @Test
    void 모든_오류_코드가_어느_API의_오류_예시에_있다() {
        Set<String> documented = new TreeSet<>();
        forEachErrorExample((op, byStatus) -> byStatus.values().forEach(examples -> documented.addAll(examples.keySet())));

        List<String> missing = Arrays.stream(ErrorCode.values())
                .filter(code -> !COMMON.contains(code))
                .map(Enum::name)
                .filter(name -> !documented.contains(name))
                .toList();
        assertThat(missing).as("어느 API의 @ApiErrors에도 없는 오류 코드").isEmpty();
    }

    @Test
    void 예시는_응답_코드와_같은_status이고_오류_코드의_메시지를_담는다() {
        forEachErrorExample((op, byStatus) -> byStatus.forEach((status, examples) -> examples.forEach((name, body) -> {
            assertThat(body.get("status")).as(op + " " + name).isEqualTo(Integer.parseInt(status));
            ErrorCode code = Arrays.stream(ErrorCode.values()).filter(c -> c.name().equals(name)).findFirst().orElse(null);
            if (code != null) {
                assertThat(code.getStatus().value()).as(op + " " + name + " 상태 코드").isEqualTo(Integer.parseInt(status));
                if (code != ErrorCode.INVALID_DRAFT) { // 게시할 때는 "필드: 메시지"로 바뀐다
                    assertThat((String) body.get("message")).as(op + " " + name).startsWith(code.getMessage());
                }
            }
        })));
    }

    @Test
    void 로그인이_필요한_API만_401_UNAUTHORIZED가_있다() {
        Map<String, Map<String, Map<String, Object>>> paths = doc.read("$.paths");
        forEachErrorExample((op, byStatus) -> {
            String[] parts = op.split(" ", 2);
            Map<String, Object> operation = paths.get(parts[1]).get(parts[0].toLowerCase());
            boolean isPublic = operation.containsKey("security") && ((List<?>) operation.get("security")).isEmpty();
            boolean has401 = byStatus.containsKey("401") && byStatus.get("401").containsKey("UNAUTHORIZED");
            assertThat(has401).as(op).isEqualTo(!isPublic);
        });
    }

    @Test
    void 글_작성은_상태_코드별_오류와_한도의_Retry_After를_보여준다() {
        String op = "$.paths['/api/posts'].post.responses";
        assertThat(doc.read(op + "['201']", Map.class)).isNotNull(); // 성공 응답은 그대로
        assertThat(doc.read(op + "['400'].content['application/json'].examples", Map.class))
                .containsKeys("VALIDATION", "BODY_UNREADABLE", "INVALID_BOARD");
        assertThat(doc.read(op + "['401'].content['application/json'].examples", Map.class)).containsKey("UNAUTHORIZED");
        assertThat(doc.read(op + "['403'].content['application/json'].examples", Map.class))
                .containsKeys("MEMBER_SUSPENDED", "EMAIL_NOT_VERIFIED", "ADMIN_ONLY_BOARD");
        assertThat(doc.read(op + "['429'].content['application/json'].examples", Map.class)).containsKey("POST_RATE_LIMITED");
        assertThat(doc.read(op + "['429'].headers", Map.class)).containsKey("Retry-After");
        assertThat(doc.read(op + "['403'].content['application/json'].schema['$ref']", String.class))
                .isEqualTo("#/components/schemas/ErrorResponse");
        assertThat(doc.read("$.components.schemas.ErrorResponse.properties", Map.class)).containsKeys("status", "message");
    }

    @Test
    void 경로와_쿼리_값은_이름이_붙은_검증_예시가_나온다() {
        assertThat(doc.read("$.paths['/api/posts/{id}'].get.responses['400'].content['application/json']"
                + ".examples['TYPE_MISMATCH_id'].value.message", String.class)).isEqualTo("id: 형식이 올바르지 않습니다.");
        assertThat(doc.read("$.paths['/api/posts'].get.responses['400'].content['application/json']"
                + ".examples['VALIDATION_size'].value.message", String.class)).isEqualTo("size: 1 이상이어야 합니다.");
        // 로그인은 공개 API라 401은 로그인 실패만 있다
        assertThat(doc.read("$.paths['/api/auth/login'].post.responses['401'].content['application/json'].examples",
                Map.class)).containsOnlyKeys("LOGIN_FAILED");
        // 로그인 시도 제한은 Retry-After를 보내지 않는다
        assertThat(doc.read("$.paths['/api/auth/login'].post.responses['429']", Map.class)).doesNotContainKey("headers");
    }
}
