# 19. API 문서 (OpenAPI)

엔드포인트가 30개 가까이 되어 README 표만으로는 요청 본문·응답 필드·오류를 알기 어렵습니다.
코드에서 OpenAPI 문서를 만들어 브라우저(Swagger UI)에서 보고 직접 호출해 볼 수 있게 합니다. 새 기능 API는 없습니다.

| 기능 | 메서드 | URL | 성공 |
| --- | --- | --- | --- |
| OpenAPI 문서 (JSON) | GET | /v3/api-docs | 200 |
| Swagger UI | GET | /swagger-ui.html | 302 → `/swagger-ui/index.html` 200 (화면) |

실패: `prod` 프로필에서는 두 경로 모두 404이고, GET이 아닌 요청은 비로그인 시 401입니다.

## 구현 방향

- 의존성 `springdoc-openapi-starter-webmvc-ui`를 추가합니다. **Spring Boot 4.1과 호환되는 버전을 먼저 확인합니다.** 맞는 버전이 없으면 이 단계는 보류합니다.
- 컨트롤러는 지금 모양을 유지하고, 문서에 꼭 필요한 정보만 애너테이션으로 더합니다.
  - 각 API의 요약 한 줄, 로그인 필요 여부(🔒), 오류 상태 코드와 01의 `{status, message}` 형식 (결정: 처음에는 API마다 적지 않았다가 41 이후 API마다 적음, 아래 참고)
  - 세션 모드(쿠키)와 JWT 모드(Bearer) 인증 방식
- 요청·응답 DTO(record)의 필드와 검증 규칙(`@Size` 등)은 springdoc이 읽어 반영합니다.

## 보안

- 문서 경로를 공개(`permitAll`)로 둡니다. 로그인 없이 볼 수 있어야 하기 때문입니다.
- 운영(`prod`)에서는 문서를 끕니다(아래 결정).
- 문서에 내부 정보(예외 클래스 이름, 설정 값)가 나오지 않는지 확인합니다.

## 결정

- 의존성은 `springdoc-openapi-starter-webmvc-ui:3.2.0`. Spring Boot 4.1.2(이 프로젝트 버전)로 빌드된 버전이다(3.2.1은 Boot 4.2.0용).
- **운영(`prod`)에서는 문서를 끈다**(`application-prod.properties`의 `springdoc.api-docs.enabled=false`, `springdoc.swagger-ui.enabled=false`). 문서 경로는 404다.
- **README의 API 표는 남기고** Swagger UI 링크를 더한다.
- 문서 경로(`GET /v3/api-docs/**`, `/swagger-ui.html`, `/swagger-ui/**`)는 `SecurityConfig.PUBLIC_ENDPOINTS`에 넣어 로그인 없이 본다. GET만 공개한다.
- `OpenApiConfig`: 제목·설명(로그인 방식, 오류 형식 `{status, message}`), 인증 방식 두 가지(`session`: 쿠키 `JSESSIONID`, `jwt`: Bearer). 기본은 모든 API에 로그인 필요로 표시하고, 공개 API(가입, 로그인, 로그아웃, 글 목록·상세, 댓글 목록, 답글 목록, JWT 모드의 토큰 재발급)는 `@SecurityRequirements`로 뺀다. 로그아웃은 Security 필터가 처리해 springdoc이 찾지 못하므로 `OpenApiConfig`에 직접 적는다(리뷰 후 문서 정정: 이전에는 "7개"에 로그아웃이 빠져 있었다). 이 목록이 `SecurityConfig.PUBLIC_ENDPOINTS`와 어긋나지 않는지 테스트로 확인한다. (23 이후 단계에서 더한 공개 API는 여기에 더하지 않는다. 공개 API의 기준은 README "구현된 API" 표에서 🔒가 없는 요청이고, `ApiDocsIntegrationTest`와 `DocsConsistencyTest`가 코드와 맞춘다.) `SecurityConfig`의 `GET /api/posts/**`는 공개지만 글 수정 이력(`/api/posts/*/revisions`, 36)만 빼서 로그인이 필요하다.
- 로그아웃(`POST /api/auth/logout`)은 컨트롤러가 아니라 Security 필터가 처리해 springdoc이 찾지 못하므로 `OpenApiConfig`에 직접 적는다. 세션·토큰이 없어도 204라 공개로 표시한다. 토큰 재발급은 JWT 모드에서만 문서에 나온다(세션 모드에는 엔드포인트가 없음). (56 이후) 소셜 로그인 콜백도 필터가 처리하지만, 클라이언트가 직접 부르지 않으므로 문서에 넣지 않습니다.
- 컨트롤러마다 `@Tag`(한국어 묶음 이름), API마다 `@Operation(summary)` 한 줄을 단다. 상태 코드별 오류 응답은 API마다 적지 않고 설명에서 README·단계 문서를 가리킨다(애너테이션이 컨트롤러보다 길어지지 않게).
  - (41 이후) 상태 코드별 오류 응답을 API마다 적는다. 컨트롤러 메서드에 `@ApiErrors({ErrorCode...})` 한 줄을 달면 `OpenApiConfig`의 `OperationCustomizer`가 상태 코드별로 묶고, 오류 코드 이름을 예시 이름으로 실제 응답 본문(`{status, message}`, 스키마 `ErrorResponse`)을 단다. 로그인이 필요한 API의 401 `UNAUTHORIZED`와, 본문·경로·쿼리 값을 받는 API의 400(검증 `필드: 메시지`, 형식 오류(`id: 형식이 올바르지 않습니다.`처럼 값 이름이 앞에 붙음), 본문 읽기 실패)은 자동으로 더한다. 작성·메일 요청 한도의 429에는 `Retry-After` 헤더를 적는다. 정지 메시지는 끝 시각이 붙은 모양으로 보인다. 어느 API에서나 드물게 나오는 오류(처리 중 삭제 404 `ALREADY_DELETED`, 405·415·500)는 API마다 적지 않고 문서 설명에 한 번 적는다. `ApiErrorsDocumentationTest`가 모든 오류 코드(`ALREADY_DELETED` 제외)가 어느 API엔가 적혀 있는지, 예시의 상태 코드가 응답 코드와 같은지, 🔒 API에만 401이 있는지 확인한다. 새 API·오류 코드를 더하면 `@ApiErrors`도 함께 고친다.
- 세션 모드에서 Swagger UI로 🔒 API를 부르려면 먼저 문서 안에서 로그인을 호출한다(같은 출처라 브라우저가 쿠키를 저장해 보낸다). JWT 모드는 Authorize에 액세스 토큰을 넣는다.

## 완료 기준

- [x] 로컬 실행에서 `/swagger-ui.html`이 열리고 모든 API가 보인다
- [x] 로그인 없이 문서 경로에 접근할 수 있고, 다른 API의 권한은 그대로다
- [x] 문서에서 세션·JWT 인증 방식으로 🔒 API를 호출해 볼 수 있다 (세션: 로컬 실행에서 문서의 로그인 호출 뒤 쿠키로 `/api/members/me` 200 확인. JWT: 문서의 Bearer 방식으로 호출하는 테스트. 브라우저 화면 클릭은 직접 확인하지 않음)
- [x] 정한 경우: `prod` 프로필에서는 문서 경로가 404다
- [x] 문서가 모든 컨트롤러를 담는지 확인하는 테스트(`/v3/api-docs`의 경로 목록)가 통과한다
- [x] `./gradlew test` 전체 통과
