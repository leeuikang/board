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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * API 문서(docs/19). 경로·요청·응답은 springdoc이 컨트롤러와 DTO에서 읽고, 여기서는 인증 방식과 공통 설명만 더한다.
 * 기본은 모든 API에 로그인이 필요하다고 표시하고, 공개 API는 컨트롤러에서 {@code @SecurityRequirements}로 뺀다.
 */
@Configuration
public class OpenApiConfig {

    static final String SESSION = "session";
    static final String JWT = "jwt";

    private static final String DESCRIPTION = """
            게시판 REST API입니다. 🔒 자물쇠가 있는 API는 로그인이 필요합니다(없으면 401).

            **로그인 방식**(서버 설정 `board.auth.mode`에 따라 하나만 동작)
            - 세션 모드(기본): 먼저 `POST /api/auth/login`을 호출하면 브라우저에 세션 쿠키가 저장되고, 이후 요청에 자동으로 실립니다.
            - JWT 모드: 로그인 응답의 액세스 토큰을 오른쪽 위 **Authorize**의 `jwt`에 넣습니다.

            **오류 응답**은 모두 `{"status": 404, "message": "..."}` 형식입니다.
            상태 코드별 의미는 저장소의 README와 `docs/`의 단계 문서를 참고하세요.
            """;

    @Bean
    OpenAPI boardOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Board API").version("v1").description(DESCRIPTION))
                .components(new Components()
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
}
