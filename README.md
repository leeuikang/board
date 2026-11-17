# board

Spring Boot 게시판 프로젝트.

게시글·댓글·회원 기능을 갖춘 JSON REST API입니다. DB는 H2 내장 DB라 앱을 재시작하면 데이터가 초기화됩니다.
단계별 상세 명세는 [`docs/`](docs/00-overview.md)에 있습니다.

## 진행 상황

7 / 9 단계 완료

| 단계 | 내용 | 상태 |
| --- | --- | --- |
| 01 | [공통 예외 처리](docs/01-common-exception.md) | ✅ 완료 |
| 02 | [게시글 CRUD + 페이지](docs/02-post.md) | ✅ 완료 |
| 03 | [댓글](docs/03-comment.md) | ✅ 완료 |
| 04 | [회원 + Security (세션/JWT)](docs/04-member.md) | ✅ 완료 |
| 05 | [게시글 검색](docs/05-post-search.md) | ✅ 완료 |
| 06 | [내 글·댓글 목록](docs/06-my-activity.md) | ✅ 완료 |
| 07 | [좋아요](docs/07-like.md) | ✅ 완료 |
| 08 | [회원 정보 수정·탈퇴](docs/08-member-update.md) | ⬜ 예정 |
| 09 | [보안 보완](docs/09-security-hardening.md) | ⬜ 예정 |

## 구현된 API

🔒 표시는 로그인이 필요한 요청입니다. 로그인하지 않고 요청하면 401을 돌려줍니다.

| 기능 | 메서드 | 경로 | 성공 응답 |
| --- | --- | --- | --- |
| 회원 가입 | POST | /api/members | 201 |
| 로그인 | POST | /api/auth/login | 200 |
| 로그아웃 | POST | /api/auth/logout | 204 |
| 내 정보 🔒 | GET | /api/members/me | 200 |
| 내 글 목록 🔒 | GET | /api/members/me/posts?page=0&size=10 | 200 + 페이지 |
| 내 댓글 목록 🔒 | GET | /api/members/me/comments?page=0&size=10 | 200 + 페이지 (게시글 제목 포함) |
| 게시글 작성 🔒 | POST | /api/posts | 201 |
| 게시글 목록·검색 | GET | /api/posts?keyword=&page=0&size=10 | 200 + 페이지 |
| 게시글 상세 | GET | /api/posts/{id} | 200 |
| 게시글 수정 🔒 | PUT | /api/posts/{id} | 200 (본인 글만, 아니면 403) |
| 게시글 삭제 🔒 | DELETE | /api/posts/{id} | 204 (본인 글만, 댓글·좋아요도 함께 삭제) |
| 좋아요 🔒 | POST | /api/posts/{id}/likes | 204 (이미 눌렀어도 204, 한 번만 셈) |
| 좋아요 취소 🔒 | DELETE | /api/posts/{id}/likes | 204 (누르지 않았어도 204) |
| 댓글 작성 🔒 | POST | /api/posts/{postId}/comments | 201 |
| 댓글 목록 | GET | /api/posts/{postId}/comments | 200 (오래된 순) |
| 댓글 수정 🔒 | PUT | /api/comments/{id} | 200 (본인 댓글만) |
| 댓글 삭제 🔒 | DELETE | /api/comments/{id} | 204 (본인 댓글만) |

목록은 모두 최신순이고 기본 10개씩 보여줍니다(`page` 0–10,000,000, `size` 1–100).
페이지 응답은 `{content, page, size, totalElements, totalPages}` 형식입니다.
게시글 응답에는 좋아요 수(`likeCount`)가 들어갑니다.

- **오류 응답**: 모든 오류는 `{ "status": 404, "message": "..." }` 형식으로 돌려줍니다(400·401·403·404·405·409·415·500).
- **검증 규칙**:
  - 게시글: 제목 1–100자, 본문 1–5000자
  - 댓글: 1–500자
  - 검색어: 50자 이하
  - 회원: 이메일 255자 이하, 비밀번호 8–50자, 닉네임 20자 이하
- **동시 요청**: 같은 글에 대한 쓰기(글 수정·삭제, 댓글, 좋아요)는 글을 잠가 차례로 처리합니다. 이미 삭제된 대상에 늦게 온 요청은 404입니다. 자세한 내용은 [`docs/00-overview.md`](docs/00-overview.md#동시-요청-처리)에 있습니다.
- **로그인 방식**: 기본은 세션(`JSESSIONID` 쿠키)입니다. `application.properties`의 `board.auth.mode=jwt`로 바꾸면 Bearer 토큰 방식으로 바뀝니다. 이때 `board.jwt.secret`(32바이트 이상)을 반드시 지정해야 합니다.

## Stack

- Java 17
- Spring Boot 4.1
- Gradle (wrapper 포함)
- JUnit 5

## 실행

```
./gradlew bootRun      # 애플리케이션 실행
./gradlew test         # 테스트
./gradlew build        # 빌드 (테스트 포함)
```

Windows PowerShell에서는 `.\gradlew`를 사용합니다.

## 개발 가이드라인

Claude Code 작업 규칙은 `CLAUDE.md`와 `.claude/skills/karpathy-guidelines/SKILL.md`에 있습니다.
출처: [forrestchang/andrej-karpathy-skills](https://github.com/forrestchang/andrej-karpathy-skills) (MIT).
