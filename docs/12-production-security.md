# 12. 운영 보안 보완

09·10은 앱 안의 인증 흐름을 다듬었습니다. 이 단계는 실제로 서버를 띄워 다른 사람이 쓰게 할 때 필요한 세 가지를 정리합니다.

| # | 항목 | 12 이전 | 바꾼 내용 |
| --- | --- | --- | --- |
| 1 | CORS | 설정 없음. 다른 출처(origin)의 브라우저 요청은 막힘 | 허용할 출처만 설정으로 열기 |
| 2 | JWT 리프레시 토큰 | 액세스 토큰 하나(기본 1시간). 로그아웃해도 토큰이 만료 전까지 유효 | 짧은 액세스 토큰 + 서버에 저장하는 리프레시 토큰 |
| 3 | 운영 환경 | 앱 밖 HTTPS 전제, 로그는 처리되지 않은 예외만, 의존성 점검 없음 | 프록시 뒤 HTTPS 설정, 보안 이벤트 로그, 의존성 취약점 점검 |

11(운영 DB 전환)의 Flyway 구성을 쓰므로 11 뒤에 했습니다(11의 PostgreSQL 확인은 아직 남아 있음). 2번은 새 테이블이 필요해 Flyway 마이그레이션(`V3__refresh_token.sql`)으로 만듭니다.

## 1. CORS

프론트엔드를 API와 다른 출처(도메인·포트가 다름)에서 띄우면 브라우저가 응답을 막습니다. 같은 출처(프록시가 `/api`를 앱으로 넘김)로 띄우면 CORS가 필요 없습니다.

- 허용할 출처는 설정 `board.cors.allowed-origins`(쉼표 구분)로 받습니다. **기본값 없음:** 비어 있으면 CORS를 켜지 않고 지금처럼 같은 출처만 됩니다. `*`는 받지 않습니다.
- 허용 메서드는 API가 쓰는 `GET, POST, PUT, PATCH, DELETE`, 허용 헤더는 `Content-Type, Authorization`입니다.
- Security 필터 체인에서 `http.cors(...)`로 켭니다. 그래야 로그인이 필요한 경로의 사전 요청(`OPTIONS`)이 401이 되지 않습니다.
- 세션 모드는 쿠키를 보내야 하므로 `allowCredentials(true)`입니다. 이 때문에 `*`를 막아야 합니다(허용한 출처는 로그인한 사용자 이름으로 요청할 수 있음).

**출처와 사이트.** 브라우저는 둘을 다르게 봅니다.
- **출처(origin):** 프로토콜 + 전체 호스트 + 포트가 모두 같아야 합니다. CORS의 기준입니다.
- **사이트(site):** 프로토콜 + 등록 도메인(`example.com`처럼 공용 접미사 바로 앞 한 단계, eTLD+1)만 같으면 됩니다. 서브도메인과 포트는 보지 않습니다. 쿠키 `SameSite`의 기준입니다.

| API가 `https://api.example.com`일 때 프론트엔드 | 같은 출처 | 같은 사이트 |
| --- | --- | --- |
| `https://app.example.com`, `https://example.com` | X (CORS 필요) | O (쿠키 실림) |
| `http://app.example.com` | X | X (프로토콜이 다름, 최신 Chrome 기준) |
| `https://example-web.com` | X | X (쿠키 안 실림) |
| `https://myapp.vercel.app`, `https://user.github.io` | X | X (`vercel.app`·`github.io`는 공용 접미사라 그 자체가 사이트가 아님) |

- 로컬의 `localhost:3000`(프론트) → `localhost:8080`(API)은 출처는 다르고 사이트는 같습니다. CORS 설정은 필요하지만 쿠키는 실립니다.
- 프론트엔드를 호스팅 서비스의 기본 도메인에 올리면 다른 사이트가 됩니다. 그 서비스에 API와 같은 도메인(예: `app.example.com`)을 연결해야 합니다.

**세션 모드와 SameSite의 관계.** 09에서 CSRF를 막으려고 세션 쿠키를 `SameSite=Lax`로 정했습니다.
- 같은 사이트의 다른 출처(예: `app.example.com` → `api.example.com`)는 쿠키가 실려 그대로 동작합니다.
- 다른 사이트(예: `example-web.com` → `api.example.com`)는 `Lax` 쿠키가 실리지 않아 로그인이 유지되지 않습니다. `SameSite=None`으로 바꾸면 09의 CSRF 방어가 사라지므로 바꾸지 않습니다.
- JWT 모드도 리프레시 토큰을 `SameSite=Strict` 쿠키로 주고받으므로(2번) 다른 사이트에서는 재발급이 되지 않습니다. 그래서 **프론트엔드는 API와 같은 사이트에 둔다**는 전제로 합니다.

## 2. JWT 리프레시 토큰

지금 JWT는 비밀번호 변경·탈퇴(10의 `credentialsChangedAt`) 외에는 서버에서 끊을 방법이 없습니다. `POST /api/auth/logout`도 JWT 모드에서는 아무것도 지우지 않아, 탈취된 토큰은 만료(1시간)까지 쓸 수 있습니다.
액세스 토큰의 수명을 줄이고, 다시 받을 때 쓰는 리프레시 토큰을 서버에 저장해 끊을 수 있게 합니다. 세션 모드는 바뀌지 않습니다.

| 기능 | 메서드 | URL | 성공 | 실패 |
| --- | --- | --- | --- | --- |
| 로그인 | POST | /api/auth/login | 200 + 액세스 토큰 + 회원 정보, 리프레시 토큰 쿠키 설정 | 지금과 같음 |
| 토큰 재발급 | POST | /api/auth/refresh | 200 + 새 액세스 토큰, 새 리프레시 토큰 쿠키 설정 | 401 쿠키 없음·만료·폐기된 토큰 (쿠키 삭제) |
| 로그아웃 | POST | /api/auth/logout | 204 (리프레시 토큰 폐기 + 쿠키 삭제) | |

- **액세스 토큰:** 지금과 같은 JWT를 응답 본문으로 줍니다. 수명만 1시간에서 15분으로 줄입니다(`board.jwt.expiration=15m`).
- **리프레시 토큰:** JWT가 아닌 무작위 값(32바이트 이상)입니다. DB에는 원문이 아닌 해시(SHA-256)만 저장합니다. DB가 유출돼도 토큰으로 쓸 수 없게 하기 위해서입니다. 수명은 14일입니다(`board.jwt.refresh-expiration=14d`).

**결정:** 리프레시 토큰은 응답 본문에 넣지 않고 쿠키로만 주고받습니다.
- 쿠키 속성은 `HttpOnly; SameSite=Strict; Path=/api/auth; Max-Age=<리프레시 수명>`이고, `Secure`는 세션 쿠키와 같이 `prod` 프로필에서만 붙입니다(로컬은 HTTP).
- `HttpOnly`라 스크립트로 읽을 수 없어 XSS로 훔칠 수 없습니다. `Strict`라 다른 사이트에서 시작한 요청에는 실리지 않아, CSRF 보호를 꺼 둔 상태(09)에서도 다른 사이트가 재발급·로그아웃을 시킬 수 없습니다.
- `Path=/api/auth`라 글·댓글 같은 다른 요청에는 실리지 않고, 재발급·로그아웃에만 실립니다.
- 액세스 토큰이 이미 만료된 뒤에 부르므로 `/api/auth/refresh`는 공개 경로(`SecurityConfig.PUBLIC_ENDPOINTS`)에 넣고, 쿠키만으로 확인합니다. 로그아웃도 액세스 토큰 없이 쿠키만으로 폐기할 수 있습니다.
- 다른 출처(같은 사이트)의 프론트엔드는 재발급·로그아웃 요청에 `credentials: 'include'`를 붙여야 쿠키가 실립니다(1번의 `allowCredentials(true)`). (56 이후) 소셜 로그인 경로(`/api/auth/oauth2`)도 이 `Path` 아래라 쿠키가 실리지만 쓰지 않습니다. JWT 모드도 소셜 로그인을 하는 동안에는 세션 쿠키를 쓰므로, 가입 마치기와 연결 시작에도 `credentials: 'include'`가 필요합니다(56).
- **회전(rotation):** 재발급할 때마다 쓴 리프레시 토큰을 폐기하고 새 토큰을 줍니다.
- **재사용 감지:** 이미 폐기된 리프레시 토큰이 다시 오면 탈취된 것으로 보고, 그 토큰에서 이어진 토큰(같은 로그인에서 나온 것)을 모두 폐기합니다. 정상 사용자도 그 기기에서 다시 로그인해야 합니다.
- **폐기 시점:** 로그아웃하면 그 토큰이 속한 로그인(묶음)의 토큰을 모두, 비밀번호 변경·탈퇴하면 그 회원의 토큰을 모두 폐기합니다. (28 이후) 비밀번호 재설정도 그 회원의 토큰을 모두 폐기합니다. (32 이후) 이메일을 바꿔도 그 회원의 토큰을 모두 폐기합니다. 재발급할 때는 회원이 있는지(탈퇴하지 않았는지) 확인합니다. 비밀번호 변경·탈퇴는 같은 트랜잭션에서 토큰을 폐기하므로, 10의 `credentialsChangedAt` 비교는 따로 하지 않습니다(폐기로 같은 효과).
- **결정:** 같은 리프레시 토큰으로 재발급 요청이 동시에 오면(새로고침 직후 여러 탭 등) 한 건만 성공하고, 나머지는 재사용으로 보지 않고 401만 줍니다.
  - 토큰 폐기를 "아직 폐기되지 않았을 때만" 하는 조건부 갱신으로 해서 한 건만 성공합니다.
  - 늦은 요청이 앞선 요청의 커밋 뒤에 토큰을 읽으면, 읽은 순간에는 이미 폐기된 토큰이라 재사용과 구별할 수 없습니다(구현 중 동시성 테스트로 확인). 그래서 **폐기된 지 유예 시간(`board.jwt.refresh-reuse-grace`, 10초) 안**에 다시 온 토큰은 동시 재발급으로 보고 401만 주고, 그 뒤에 온 토큰만 재사용으로 봅니다.
  - **한계:** 공격자가 정상 사용자의 재발급 뒤 10초 안에 훔친 토큰을 쓰면 재사용으로 감지되지 않습니다(그 요청은 401이라 새 토큰을 얻지는 못함).
- **결정:** 만료된 행은 매일 새벽 4시에 지웁니다(`RefreshTokenService.deleteExpired`, `@Scheduled`). 폐기됐지만 만료되지 않은 행은 재사용 감지에 필요해 남깁니다. (25 이후) `@EnableScheduling`은 공통 설정(`SchedulingConfig`)으로 옮겼지만, 이 정리는 빈이 JWT 모드에만 있어 지금처럼 JWT 모드에서만 돕니다.

구현 메모:
- **잠금 순서:** 재발급은 토큰을 읽은 뒤 회원을 먼저 잠그고(`MemberRepository.findByIdForUpdate`), 그다음 토큰을 갱신·추가합니다. 비밀번호 변경·탈퇴(회원 잠금 → 토큰 일괄 폐기)와 같은 "회원 → 토큰" 순서라, 운영 DB에서 새 토큰 행의 FK 확인 잠금과 엇갈려 교착하지 않습니다. 로그아웃은 회원을 잠그지 않고 묶음의 토큰 행만 갱신합니다. 묶음 전체를 폐기하는 이유는, 같은 쿠키로 진행 중이던 재발급이 먼저 끝나면 그 토큰 하나만 폐기해서는 새로 나간 토큰이 살아남기 때문입니다(리뷰에서 발견).
- 로그아웃·비밀번호 변경·탈퇴로 폐기된 토큰이 유예 시간 뒤에 다시 와도 재사용으로 기록됩니다(`REFRESH_TOKEN_REUSE`). 정상 클라이언트는 쿠키가 지워져 보내지 않으므로, 이것도 의심할 만한 요청으로 봅니다.
- 재사용 감지로 묶음을 폐기한 뒤 401을 던져도 폐기가 남도록 `rotate`는 `BusinessException`으로 롤백하지 않습니다.
- 재발급할 때마다 리프레시 토큰의 수명이 새로 시작합니다(14일 동안 쓰지 않으면 다시 로그인).
- 세션 모드에는 `/api/auth/refresh`가 없습니다(404). 로그인 시각 기록 등 세션 동작은 그대로입니다.
- **남은 빈틈(10과 같음):** 로그인은 회원을 잠그지 않으므로, 옛 비밀번호로 로그인하는 요청이 비밀번호 검사를 통과한 직후 비밀번호 변경이 끝나면 그 로그인의 리프레시 토큰이 폐기되지 않고 남을 수 있습니다.

## 3. 운영 환경

### HTTPS
TLS는 앱 앞의 리버스 프록시(또는 로드밸런서)에서 처리하고, HTTP → HTTPS 리다이렉트도 프록시에서 합니다. 앱은 다음만 맞춥니다.
- `prod` 프로필에 `server.forward-headers-strategy=native`. 프록시가 보낸 `X-Forwarded-Proto`·`X-Forwarded-For`를 믿어, 요청을 HTTPS로 인식하고 실제 클라이언트 IP를 얻습니다.
  - Spring Security의 HSTS 헤더는 HTTPS 요청에만 붙으므로, 이 설정이 없으면 HSTS가 빠집니다.
  - Tomcat은 기본으로 사설 IP 대역의 프록시만 믿습니다. 프록시가 공인 IP라면 `server.tomcat.remoteip.internal-proxies`를 지정합니다.
- 세션 쿠키 `Secure`는 11에서 이미 켰습니다.
- (19 이후) `prod` 프로필은 API 문서(`springdoc.api-docs`·`springdoc.swagger-ui`)를 끕니다. 문서 경로는 404입니다.
- (42 이후) 파일 올리기(42) 때문에 프록시의 요청 본문 한도를 `spring.servlet.multipart.max-request-size`(6MB) 이상으로 둡니다. 더 작으면 프록시가 앱의 `{status, message}`가 아닌 413을 돌려줍니다.
- (56 이후) 소셜 로그인의 콜백 주소와 연결 주소는 요청의 `Host`로 만들므로, 프록시가 원래 `Host`를 넘겨야 합니다(56).

### 보안 이벤트 로그
지금은 처리되지 않은 예외(500)만 로그에 남습니다(`GlobalExceptionHandler`). 공격을 알아차리고 사고 후 추적할 수 있게 아래를 남깁니다.
- 로그인 성공·실패, 로그인 차단(429), 비밀번호 변경, 탈퇴, (2번 이후) 리프레시 토큰 재사용 감지.
- (13 이후) 이후 단계에서 더한 이벤트(관리자 작업, 비밀번호 재설정, 이메일 인증·변경, 신고 자동 숨김 등)는 아래 "보안 이벤트 목록"에 모읍니다. (40 이후) 관리자 작업은 DB의 작업 기록에도 따로 남아 `GET /api/admin/audit-logs`로 조회합니다(기준 목록은 40의 "남기는 작업"). 이 보안 로그는 그대로 둡니다.
- 남기는 값: 회원 id(있으면), 클라이언트 IP, 결과. **비밀번호·토큰·세션 id는 절대 남기지 않습니다.**
- **결정:** 회원은 id로만 남기고, 가입되지 않은 이메일(로그인 실패·차단)은 마스킹해 남깁니다(`a***@example.com`). 도메인의 영문·숫자·`.`·`-` 외 문자는 `?`로 바꿔, 줄바꿈 등으로 가짜 로그 줄을 끼워 넣지 못하게 합니다.
- 로그는 별도 로거 `board.security`로 남겨(`SecurityEventLogger`), 운영에서 따로 모으거나 알림을 걸 수 있게 합니다. 형식: `event=LOGIN_FAILURE memberId=3 ip=10.0.0.5`.
- 비밀번호 변경·탈퇴의 현재 비밀번호 확인 실패는 이번 범위(위 목록)에 넣지 않았습니다.

#### 보안 이벤트 목록

지금 남기는 이벤트 전체입니다. **이 표가 기준**이고(README 등에서는 여기로 링크), `SecurityEventLogger`의 모든 이벤트가 여기 있는지는 `DocsConsistencyTest`가 확인합니다. 모든 줄에 `ip`가 붙습니다. 회원은 id로 남기고, 가입되지 않은 이메일만 마스킹해 남깁니다.

| 이벤트 | 언제 | 남기는 값 | 단계 |
| --- | --- | --- | --- |
| `LOGIN_SUCCESS` | 로그인 성공(이메일·비밀번호. 소셜은 아래 `SOCIAL_LOGIN_SUCCESS`) | memberId | 12 |
| `LOGIN_FAILURE` | 로그인 실패 | memberId 또는 마스킹한 이메일 | 12 |
| `LOGIN_BLOCKED` | 실패 횟수 초과로 막힘(429) | memberId 또는 마스킹한 이메일 | 12 |
| `PASSWORD_CHANGED` | 비밀번호 변경 | memberId | 12 |
| `WITHDRAWN` | 탈퇴 | memberId | 12 |
| `REFRESH_TOKEN_REUSE` | 폐기된 리프레시 토큰 재사용 감지 | memberId | 12 |
| `ADMIN_DELETE_POST`·`ADMIN_DELETE_COMMENT` | 관리자가 남의 글·댓글 삭제 | adminId, postId·commentId | 13 |
| `REPORTS_DISMISSED`·`COMMENT_REPORTS_DISMISSED` | 글·댓글 신고 기각 | adminId, postId·commentId, count | 13, 17 |
| `POST_REPORTS_RESOLVED`·`COMMENT_REPORTS_RESOLVED` | 글·댓글 신고 승인(글·댓글을 지움, 정지했으면 `MEMBER_SUSPENDED`도 남김) | adminId, postId·commentId, 승인한 신고 수 count | 41 |
| `MESSAGE_REPORTS_DISMISSED`·`MESSAGE_REPORTS_RESOLVED` | 쪽지 신고 기각·승인(쪽지는 지우지 않음, 정지했으면 `MEMBER_SUSPENDED`도 남김, 쪽지 내용은 남기지 않음) | adminId, messageId | 57 |
| `ROLE_CHANGED` | 역할 변경(실제로 바뀐 경우만) | adminId, memberId, role | 13 |
| `MEMBER_SUSPENDED`·`MEMBER_UNSUSPENDED` | 회원 정지·해제(해제는 실제로 풀린 경우만, 사유는 남기지 않음) | adminId, memberId, (정지) until 또는 `PERMANENT` | 21 |
| `POST_PINNED`·`POST_UNPINNED` | 글 고정·해제(실제로 바뀐 경우만) | adminId, postId | 24 |
| `PASSWORD_RESET_REQUESTED`·`PASSWORD_RESET` | 재설정 메일 요청(가입된 회원만)·재설정 | memberId | 28 |
| `EMAIL_VERIFIED` | 이메일 인증(56 이후 구글이 인증한 이메일로 소셜 가입할 때 포함) | memberId | 29 |
| `EMAIL_CHANGE_REQUESTED`·`EMAIL_CHANGED` | 이메일 변경 요청·변경(이메일 원문은 남기지 않음) | memberId | 32 |
| `SOCIAL_LOGIN_SUCCESS`·`SOCIAL_LOGIN_FAILURE` | 소셜 로그인(가입 직후 포함) 성공·실패(연결 실패 포함) | (성공) memberId, provider, (실패) 돌려보낸 오류 코드 reason, OAuth 오류 코드 detail | 56 |
| `SOCIAL_LINKED`·`SOCIAL_UNLINKED` | 소셜 계정 연결·해제 | memberId, provider | 56 |
| `POST_AUTO_HIDDEN`·`COMMENT_AUTO_HIDDEN` | 신고 자동 숨김 | postId·commentId, count | 33 |
| `POST_UNHIDDEN`·`COMMENT_UNHIDDEN` | 기각으로 숨김 해제 | adminId, postId·commentId | 33 |

토큰·비밀번호·세션 id는 어떤 이벤트에도 남기지 않습니다.

### 의존성 취약점 점검
저장소가 GitHub에 있으므로 Dependabot(`.github/dependabot.yml`, `gradle` 생태계, 주 1회)으로 취약한 의존성의 업데이트 PR을 받습니다. 코드 변경은 없습니다.

### 상태 확인
**결정:** Spring Boot Actuator를 넣고 `/actuator/health`만 노출·공개합니다(`{"status":"UP"}`, 세부 정보 없음). 다른 actuator 엔드포인트는 노출하지 않으며, 경로가 있어도 로그인이 필요합니다(401). (28 이후) 메일 상태 확인(`management.health.mail.enabled=false`)은 끕니다. 공개 상태 확인이 부를 때마다 SMTP에 로그인하지 않고, 메일 장애로 503이 되지 않게 하기 위해서입니다.

## 결정

- **결정:** 프론트엔드는 API와 같은 사이트의 다른 도메인(예: `app.example.com` → `api.example.com`)에 둡니다. 허용 출처는 배포할 때 `board.cors.allowed-origins`(환경변수 `BOARD_CORS_ALLOWED_ORIGINS`)로 정하고, 기본값은 비워 둡니다.
- 동시 재발급·토큰 정리·로그의 이메일·Actuator는 위 각 섹션의 **결정**을 보세요.

## 완료 기준

- [x] 허용한 출처의 사전 요청·실제 요청에 CORS 헤더가 붙고, 허용하지 않은 출처에는 붙지 않는다
- [x] 로그인이 필요한 경로의 사전 요청(`OPTIONS`)이 401이 아니다
- [x] `board.cors.allowed-origins`가 비어 있으면 지금과 같이 동작한다
- [x] (JWT) 리프레시 토큰으로 새 액세스·리프레시 토큰을 받고, 쓴 리프레시 토큰은 다시 쓸 수 없다
- [x] (JWT) 폐기된 리프레시 토큰을 다시 쓰면 같은 로그인에서 나온 토큰이 모두 폐기된다
- [x] (JWT) 로그아웃·비밀번호 변경·탈퇴 후 그 리프레시 토큰으로 재발급하면 401이다
- [x] (JWT) 리프레시 토큰은 응답 본문에 없고, `HttpOnly; SameSite=Strict; Path=/api/auth` 쿠키로만 내려간다(`prod`는 `Secure` 포함)
- [x] (JWT) 재발급 실패·로그아웃 응답은 리프레시 토큰 쿠키를 지운다
- [x] DB에는 리프레시 토큰 원문이 저장되지 않는다
- [x] `prod` 프로필에서 `X-Forwarded-Proto: https` 요청에 HSTS 헤더가 붙는다
- [x] 로그인 실패·차단·비밀번호 변경·탈퇴가 보안 로그에 남고, 로그에 비밀번호·토큰이 없다
- [x] (JWT) 같은 리프레시 토큰으로 동시에 재발급하면 한 건만 성공하고, 성공한 쪽의 새 토큰은 계속 쓸 수 있다
- [x] `/actuator/health`는 로그인 없이 상태만 보이고, 다른 actuator 엔드포인트는 공개되지 않는다
- [x] Dependabot 설정이 추가된다
- [x] `./gradlew test` 전체 통과
