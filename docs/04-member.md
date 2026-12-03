# 04. 회원 (member) + Security

회원은 이메일·비밀번호·닉네임으로 가입하고, 로그인한 사람만 글과 댓글을 쓸 수 있습니다.
자기가 쓴 글·댓글만 수정·삭제할 수 있고, 조회는 누구나 가능합니다.
(13 이후) 관리자는 남의 글·댓글도 삭제할 수 있습니다(수정은 불가).
(21 이후) 회원 정보 응답(가입·로그인·내 정보)에 `suspended`·`suspendedUntil`·`suspensionReason`이 더해졌습니다(정지 중이 아니면 false·null·null).
(29 이후) `emailVerified`도 더해졌고, 가입하면 인증 메일이 나갑니다. 인증 전에는 글·댓글 작성과 신고가 403입니다(29).

| 기능 | 메서드 | 경로 | 성공 응답 |
| --- | --- | --- | --- |
| 가입 | POST | /api/members | 201 ((21 이후) 정지 중에 탈퇴한 이메일은 정지가 끝날 때까지 403) |
| 로그인 | POST | /api/auth/login | 200 |
| 로그아웃 | POST | /api/auth/logout | 204 |
| 내 정보 | GET | /api/members/me | 200 + 회원 정보 |

비밀번호는 BCrypt로 암호화해 저장하고, 이메일은 중복 가입할 수 없습니다(409).

검증 규칙: 이메일은 형식 검사와 255자 이하(DB 컬럼 길이), 비밀번호는 8–50자이면서 72바이트 이하(BCrypt 한계), 닉네임은 20자 이하입니다. 어기면 400입니다.
이 단계에서 게시글·댓글의 작성자 문자열을 회원 연관관계로 바꿉니다.

**결정:** 로그인 방식은 세션. 학습용 REST API라면 세션이 더 단순합니다.

JWT로도 갈아끼울 수 있습니다. `application.properties`의 `board.auth.mode`를 `jwt`로 바꾸면 됩니다(기본 `session`).

| 항목 | session | jwt |
| --- | --- | --- |
| 로그인 응답 | 회원 정보 | `{accessToken, tokenType: "Bearer", member}` (12 이후 리프레시 토큰을 `refresh_token` 쿠키로 함께 줌) |
| 인증 방법 | `JSESSIONID` 쿠키 | `Authorization: Bearer <토큰>` |
| 로그아웃 | 세션 무효화 후 204 | 204만 반환(클라이언트가 토큰 폐기). 12 이후 리프레시 토큰 폐기 + 쿠키 삭제 |
| 설정 | — | `board.jwt.secret`(HS256, 32바이트 이상, **기본값 없음** — `BOARD_JWT_SECRET` 환경변수 등으로 반드시 지정, 없으면 시작 실패), `board.jwt.expiration`(기본 1h, 12에서 15m), 리프레시 토큰 없음(12에서 추가, `POST /api/auth/refresh`) |

## 완료 기준

- [x] 로그인 없이 글 작성 시 401
- [x] 남의 글 수정·삭제 시 403
- [x] `./gradlew test` 전체 통과
- [x] (JWT 모드) 로그인 시 Bearer 토큰 발급, 토큰 없음·위조·만료 시 401
- [x] (JWT 모드) 공개 요청(가입·로그인·조회)은 잘못된 토큰이 붙어도 통과 (19 이후 API 문서 경로도 같음)
