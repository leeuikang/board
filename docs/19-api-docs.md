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
  - 각 API의 요약 한 줄, 로그인 필요 여부(🔒), 오류 상태 코드와 01의 `{status, message}` 형식 (결정: 오류 코드는 API마다 적지 않음, 아래 참고)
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
- `OpenApiConfig`: 제목·설명(로그인 방식, 오류 형식 `{status, message}`), 인증 방식 두 가지(`session`: 쿠키 `JSESSIONID`, `jwt`: Bearer). 기본은 모든 API에 로그인 필요로 표시하고, 공개 API(가입, 로그인, 로그아웃, 글 목록·상세, 댓글 목록, 답글 목록, JWT 모드의 토큰 재발급)는 `@SecurityRequirements`로 뺀다. 로그아웃은 Security 필터가 처리해 springdoc이 찾지 못하므로 `OpenApiConfig`에 직접 적는다(리뷰 후 문서 정정: 이전에는 "7개"에 로그아웃이 빠져 있었다). 이 목록이 `SecurityConfig.PUBLIC_ENDPOINTS`와 어긋나지 않는지 테스트로 확인한다. (23 이후) 게시판 목록(`GET /api/boards`)도 공개 API라 `@SecurityRequirements`로 뺀다. (24 이후) 고정 공지(`GET /api/posts/notices`)도 같다. (27 이후) 회원 글 목록(`GET /api/members/{id}/posts`)도 공개 API다. `SecurityConfig`에는 숫자 id(`{id:\d+}`)만 공개로 넣어, 내 글 목록(`/api/members/me/posts`)은 그대로 로그인이 필요하다. (28 이후) 비밀번호 재설정 메일 요청(`POST /api/auth/password-reset`)·재설정(`POST /api/auth/password-reset/confirm`)도 공개 API다. (29 이후) 이메일 인증 확인(`POST /api/auth/email-verification/confirm`)도 공개 API다. (32 이후) 이메일 변경 확인(`POST /api/auth/email-change/confirm`)도 공개 API다. (34 이후) 인기 글(`GET /api/posts/popular`)도 공개 API다. `SecurityConfig`는 이미 `GET /api/posts/**`로 열려 있어 바꾸지 않았다. (36 이후) 글 수정 이력(`GET /api/posts/{id}/revisions`)은 로그인이 필요한 API라 `@SecurityRequirements`로 빼지 않았고, `SecurityConfig`에서는 `GET /api/posts/**`에서 이 경로만 제외했다(`AndRequestMatcher` + `NegatedRequestMatcher`).
- 로그아웃(`POST /api/auth/logout`)은 컨트롤러가 아니라 Security 필터가 처리해 springdoc이 찾지 못하므로 `OpenApiConfig`에 직접 적는다. 세션·토큰이 없어도 204라 공개로 표시한다. 토큰 재발급은 JWT 모드에서만 문서에 나온다(세션 모드에는 엔드포인트가 없음).
- 컨트롤러마다 `@Tag`(한국어 묶음 이름), API마다 `@Operation(summary)` 한 줄을 단다. 상태 코드별 오류 응답은 API마다 적지 않고 설명에서 README·단계 문서를 가리킨다(애너테이션이 컨트롤러보다 길어지지 않게).
- 세션 모드에서 Swagger UI로 🔒 API를 부르려면 먼저 문서 안에서 로그인을 호출한다(같은 출처라 브라우저가 쿠키를 저장해 보낸다). JWT 모드는 Authorize에 액세스 토큰을 넣는다.

## 완료 기준

- [x] 로컬 실행에서 `/swagger-ui.html`이 열리고 모든 API가 보인다
- [x] 로그인 없이 문서 경로에 접근할 수 있고, 다른 API의 권한은 그대로다
- [x] 문서에서 세션·JWT 인증 방식으로 🔒 API를 호출해 볼 수 있다 (세션: 로컬 실행에서 문서의 로그인 호출 뒤 쿠키로 `/api/members/me` 200 확인. JWT: 문서의 Bearer 방식으로 호출하는 테스트. 브라우저 화면 클릭은 직접 확인하지 않음)
- [x] 정한 경우: `prod` 프로필에서는 문서 경로가 404다
- [x] 문서가 모든 컨트롤러를 담는지 확인하는 테스트(`/v3/api-docs`의 경로 목록)가 통과한다
- [x] `./gradlew test` 전체 통과
