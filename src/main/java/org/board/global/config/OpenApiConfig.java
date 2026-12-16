package org.board.global.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import jakarta.validation.Constraint;
import jakarta.validation.Valid;
import org.board.global.exception.ErrorCode;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.HandlerMethod;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.lang.annotation.Annotation;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * API 문서(docs/19). 경로·요청·응답은 springdoc이 컨트롤러와 DTO에서 읽고, 여기서는 인증 방식과 공통 설명만 더한다.
 * 기본은 모든 API에 로그인이 필요하다고 표시하고, 공개 API는 컨트롤러에서 {@code @SecurityRequirements}로 뺀다.
 */
@Configuration
public class OpenApiConfig {

    static final String SESSION = "session";
    static final String JWT = "jwt";
    static final String ERROR_SCHEMA = "ErrorResponse";

    private static final String DESCRIPTION = """
            게시판 REST API입니다. 🔒 자물쇠가 있는 API는 로그인이 필요합니다(없으면 401).

            **로그인 방식**(서버 설정 `board.auth.mode`에 따라 하나만 동작)
            - 세션 모드(기본): 먼저 `POST /api/auth/login`을 호출하면 브라우저에 세션 쿠키가 저장되고, 이후 요청에 자동으로 실립니다.
            - JWT 모드: 로그인 응답의 액세스 토큰을 오른쪽 위 **Authorize**의 `jwt`에 넣습니다.

            **오류 응답**은 모두 `{"status": 404, "message": "..."}` 형식입니다.
            API마다 상태 코드별로 나올 수 있는 오류를 예시로 적었습니다(예시 이름은 서버의 오류 코드).
            그 밖에 어느 API에서나 드물게 나오는 공통 오류가 있습니다: 처리 중 다른 요청이 대상을 지움(404 `요청한 대상이 이미 삭제되었습니다.`),
            지원하지 않는 메서드(405)·Content-Type(415), 서버 오류(500).
            """;

    @Bean
    OpenAPI boardOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Board API").version("v1").description(DESCRIPTION))
                .components(new Components()
                        .addSchemas(ERROR_SCHEMA, new ObjectSchema()
                                .description("오류 응답(docs/01)")
                                .addProperty("status", new IntegerSchema().description("HTTP 상태 코드"))
                                .addProperty("message", new StringSchema().description("사용자에게 보여 줄 메시지")))
                        .addSecuritySchemes(SESSION, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.COOKIE).name("JSESSIONID")
                                .description("세션 모드. 로그인하면 브라우저가 쿠키를 자동으로 보냅니다."))
                        .addSecuritySchemes(JWT, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                                .description("JWT 모드. 로그인 응답의 accessToken을 넣습니다.")))
                // 둘 중 하나면 된다
                .addSecurityItem(new SecurityRequirement().addList(SESSION))
                .addSecurityItem(new SecurityRequirement().addList(JWT))
                // 로그아웃은 컨트롤러가 아니라 Security 필터가 처리해 springdoc이 찾지 못하므로 직접 적는다
                .path("/api/auth/logout", new PathItem().post(new Operation()
                        .addTagsItem("인증")
                        .summary("로그아웃")
                        // 세션·토큰이 없거나 만료돼도 204라 로그인이 필요하지 않다
                        .security(List.of())
                        .description("세션 모드는 세션을 지우고, JWT 모드는 리프레시 토큰을 폐기하고 쿠키를 지웁니다.")
                        .responses(new ApiResponses().addApiResponse("204", new ApiResponse().description("로그아웃됨")))));
    }

    /**
     * API마다 오류 응답을 더한다(docs/19). 상태 코드별로 묶고, 오류 코드마다 실제 응답 본문을 예시로 단다.
     * 로그인이 필요한 API는 401, 경로·쿼리·본문을 받는 API는 400(검증·형식)을 자동으로 더하고, 나머지는 {@link ApiErrors}에서 읽는다.
     */
    @Bean
    OperationCustomizer errorResponses() {
        return (operation, handlerMethod) -> {
            Map<Integer, Map<String, String>> byStatus = new TreeMap<>();
            addRequestErrors(byStatus, handlerMethod);
            List<SecurityRequirement> security = operation.getSecurity();
            if (security == null || !security.isEmpty()) { // null이면 전역 설정(로그인 필요)을 따른다
                add(byStatus, ErrorCode.UNAUTHORIZED);
            }
            ApiErrors errors = handlerMethod.getMethodAnnotation(ApiErrors.class);
            if (errors != null) {
                for (ErrorCode code : errors.value()) {
                    add(byStatus, code);
                }
            }
            if (operation.getResponses() == null) {
                operation.setResponses(new ApiResponses());
            }
            byStatus.forEach((status, examples) -> operation.getResponses()
                    .putIfAbsent(String.valueOf(status), errorResponse(status, examples)));
            return operation;
        };
    }

    /** 요청 값 검증(400)의 예시. 메시지 형식은 GlobalExceptionHandler와 같다. */
    private static void addRequestErrors(Map<Integer, Map<String, String>> byStatus, HandlerMethod handlerMethod) {
        for (MethodParameter parameter : handlerMethod.getMethodParameters()) {
            if (parameter.hasParameterAnnotation(RequestBody.class)) {
                if (parameter.hasParameterAnnotation(Valid.class)) {
                    example(byStatus, 400, "VALIDATION", "필드: 검증 메시지 (예: title: 제목은 필수입니다.)");
                }
                example(byStatus, 400, "BODY_UNREADABLE", "요청 본문을 읽을 수 없습니다.");
                continue;
            }
            String name = parameterName(parameter);
            if (name == null) {
                continue;
            }
            String constraintMessage = constraintMessage(parameter);
            if (constraintMessage != null) {
                example(byStatus, 400, "VALIDATION_" + name, name + ": " + constraintMessage);
            }
            if (parameter.getParameterType() != String.class) {
                example(byStatus, 400, "TYPE_MISMATCH_" + name, name + ": 형식이 올바르지 않습니다.");
            }
        }
    }

    /** 경로·쿼리·쿠키 값이면 그 이름, 아니면(Principal 등) null. */
    private static String parameterName(MethodParameter parameter) {
        PathVariable path = parameter.getParameterAnnotation(PathVariable.class);
        RequestParam query = parameter.getParameterAnnotation(RequestParam.class);
        String declared = path != null ? path.value() : query != null ? query.value() : null;
        if (path == null && query == null) {
            return null;
        }
        if (declared != null && !declared.isEmpty()) {
            return declared;
        }
        parameter.initParameterNameDiscovery(new DefaultParameterNameDiscoverer());
        return parameter.getParameterName();
    }

    /** 경로·쿼리 값에 단 검증 애너테이션(@Min 등) 가운데 첫 번째의 메시지. */
    private static String constraintMessage(MethodParameter parameter) {
        for (Annotation annotation : parameter.getParameterAnnotations()) {
            if (annotation.annotationType().isAnnotationPresent(Constraint.class)) {
                Object message = AnnotationUtils.getValue(annotation, "message");
                return message == null ? null : message.toString();
            }
        }
        return null;
    }

    private static void add(Map<Integer, Map<String, String>> byStatus, ErrorCode code) {
        example(byStatus, code.getStatus().value(), code.name(), exampleMessage(code));
    }

    /** 응답에 상황별 값이 붙는 오류는 붙은 모양으로 보여 준다. */
    private static String exampleMessage(ErrorCode code) {
        return switch (code) {
            // MemberSuspendedException: 끝 시각(UTC) 또는 "(영구 정지)"가 붙는다
            case MEMBER_SUSPENDED, SIGN_UP_SUSPENDED, EMAIL_CHANGE_SUSPENDED ->
                    code.getMessage() + " (2027-01-01T00:00:00Z 까지)";
            // InvalidDraftException: 글 작성 검증과 같은 "필드: 메시지"
            case INVALID_DRAFT -> "title: 제목은 필수입니다.";
            default -> code.getMessage();
        };
    }

    private static void example(Map<Integer, Map<String, String>> byStatus, int status, String name, String message) {
        byStatus.computeIfAbsent(status, s -> new LinkedHashMap<>()).put(name, message);
    }

    private static ApiResponse errorResponse(int status, Map<String, String> examples) {
        StringBuilder description = new StringBuilder(HttpStatus.valueOf(status).getReasonPhrase());
        MediaType mediaType = new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + ERROR_SCHEMA));
        examples.forEach((name, message) -> {
            description.append("\n- `").append(name).append("`: ").append(message);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("status", status);
            body.put("message", message);
            mediaType.addExamples(name, new Example().summary(message).value(body));
        });
        ApiResponse response = new ApiResponse().description(description.toString())
                .content(new Content().addMediaType("application/json", mediaType));
        if (examples.keySet().stream().anyMatch(name -> name.endsWith("_RATE_LIMITED"))) {
            response.addHeaderObject(HttpHeaders.RETRY_AFTER, new Header()
                    .description("다시 시도할 수 있을 때까지 남은 초(작성·메일 요청 한도)")
                    .schema(new IntegerSchema()));
        }
        return response;
    }
}
