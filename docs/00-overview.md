# 00. 개요

Spring Boot 4.1 / Java 17로 게시글·댓글·회원 기능을 갖춘 게시판 REST API를 만듭니다.
기능은 아래 순서대로 하나씩 구현하고, 단계마다 완료 기준을 통과한 뒤 커밋합니다.

## 진행 순서

- [x] 의존성 추가 — 테스트 통과
- [x] [01. 공통 예외 처리](01-common-exception.md)
- [x] [02. 게시글](02-post.md)
- [x] [03. 댓글](03-comment.md)
- [x] [04. 회원 + Security](04-member.md)
- [x] [05. 게시글 검색](05-post-search.md)
- [x] [06. 내 글·댓글 목록](06-my-activity.md)
- [x] [07. 좋아요](07-like.md)
- [x] [08. 회원 정보 수정·탈퇴](08-member-update.md)
- [x] [09. 보안 보완](09-security-hardening.md)
- [x] [10. 리뷰 후속 보완](10-review-followups.md)
- [ ] [11. 운영 DB 전환](11-production-db.md) — 보류: 구현은 끝났고 PostgreSQL 확인에 Docker가 필요
- [x] [12. 운영 보안 보완](12-production-security.md)
- [x] [13. 관리자 권한 + 신고](13-admin-report.md)
- [x] [14. 조회수 + 정렬](14-view-count-sort.md)
- [x] [15. 대댓글](15-comment-reply.md)
- [x] [16. 글 댓글 수 + 댓글순 정렬](16-comment-count.md)
- [x] [17. 댓글 신고](17-comment-report.md)
- [x] [18. 스크랩 (북마크)](18-bookmark.md)
- [x] [19. API 문서 (OpenAPI)](19-api-docs.md)
- [x] [20. 글·댓글 작성 속도 제한](20-write-rate-limit.md)
- [x] [21. 회원 정지 (관리자)](21-member-suspension.md)
- [x] [22. 알림](22-notification.md)
- [x] [23. 게시판 분리 (카테고리)](23-board-category.md)

작고 빠른 작업 (24–27):

- [x] [24. 고정 공지](24-pinned-notice.md)
- [x] [25. 오래된 알림 정리](25-notification-cleanup.md)
- [x] [26. 정지 회원 목록 (관리자)](26-suspended-members.md)
- [x] [27. 회원 글 목록 (공개)](27-member-posts.md)

중간 크기 기능 (28–30):

- [x] [28. 비밀번호 재설정 (메일)](28-password-reset.md) — 25의 예약 작업 설정을 쓴다(만료 토큰 정리)
- [x] [29. 이메일 인증](29-email-verification.md) — 28의 메일 발송·토큰을 쓴다
- [x] [30. 회원 차단](30-member-block.md) — 27의 `authorId`로 회원을 가리키고, 05·23·27의 목록에 조건이 들어간다(24 고정 공지는 결정에 따라 제외)

추천 작업 (31–33):

- [x] [31. 조회수 중복 방지](31-view-count-dedupe.md) — 14의 조회수 (나), 28의 메모리 기록 방식과 30의 공개 조회 로그인 읽기를 쓴다
- [x] [32. 이메일 변경](32-email-change.md) — 28·29의 메일 발송·토큰을 쓰고, 바꾸면 10·12처럼 모든 로그인이 끊긴다
- [x] [33. 신고 자동 숨김](33-report-auto-hide.md) — 13·17의 신고를 세고, 숨김 표시는 30의 가림 방식을 쓴다

단계마다 `./gradlew test`로 테스트를, `code-reviewer`로 변경 사항을 확인합니다.

## 패키지 구조

```
org/board
├── post/     controller · service · repository · domain · dto
├── comment/  controller · service · repository · domain · dto
├── member/   controller · service · repository · domain · dto
├── report/   controller · service · repository · domain · dto (13)
├── notification/ controller · service · repository · domain · dto (22)
├── board/   controller · service · repository · domain · dto (23)
└── global/   config · domain · dto · exception · mail(28)
```

## 기술 결정

JSON을 주고받는 REST API로 만들고, DB는 설치가 필요 없는 H2 내장 DB로 시작합니다. H2는 앱을 재시작하면 데이터가 초기화됩니다.
11부터 운영은 PostgreSQL(`prod` 프로필, 스키마는 Flyway)이고, 로컬 실행과 대부분의 테스트는 H2 그대로입니다.

| 의존성 | 용도 | 추가 시점 |
| --- | --- | --- |
| spring-boot-starter-webmvc | REST API (컨트롤러, JSON) | 추가함 |
| spring-boot-starter-data-jpa | 엔티티·리포지토리 | 추가함 |
| spring-boot-starter-validation | 요청 값 검증 (@NotBlank 등) | 추가함 |
| h2 | 내장 DB (실행 시에만) | 추가함 |
| webmvc-test, data-jpa-test, security-test | 컨트롤러·리포지토리·로그인 테스트 | 추가함 (security-test는 04) |
| spring-boot-starter-security | 로그인·권한 | 추가함 (04) |
| spring-boot-starter-oauth2-resource-server | JWT 모드 토큰 발급·검증 | 추가함 (04) |
| postgresql, spring-boot-starter-flyway·flyway-database-postgresql, (테스트) spring-boot-testcontainers·testcontainers-postgresql | 운영 DB 접속·스키마 마이그레이션·실제 DB 테스트 | 추가함 (11) |
| spring-boot-starter-actuator | 상태 확인(`/actuator/health`만 공개) | 추가함 (12) |
| springdoc-openapi-starter-webmvc-ui | API 문서(Swagger UI, `prod`에서는 끔) | 추가함 (19, 3.2.0) |
| spring-boot-starter-mail | 비밀번호 재설정·이메일 인증 메일 발송 | 추가함 (28) |

Security는 넣는 순간 모든 API에 로그인을 요구하므로, 회원 기능을 만들 때 추가합니다.

### 동시 요청 처리

H2는 외래키를 확인할 때 부모 행을 잠그지 않습니다. 그래서 글 삭제와 댓글·좋아요 작성이 겹치면 500이 나거나 지워진 글을 가리키는 데이터가 남을 수 있습니다. 이를 막기 위해 아래처럼 정했습니다.

- **글 단위 잠금:** 글과 그 글에 딸린 데이터를 바꾸는 요청(글 수정·삭제, 댓글·답글 작성·수정·삭제, 좋아요·취소, 스크랩·취소, 글·댓글 신고·기각)은 `PostRepository.findByIdForUpdate`(`SELECT ... FOR UPDATE`)로 글을 잠그고 시작합니다. 같은 글에 대한 쓰기는 차례로 처리되고, 목록 조회는 잠금과 무관합니다. (14 이후) 글 상세는 조회수를 DB에서 한 번에 올리느라 글 행에 잠깐 쓰기 잠금을 걸어, 같은 글을 잠근 위 요청들이 끝날 때까지 기다립니다(회원은 잠그지 않음, 14 참고). (31 이후) 같은 사람이 1시간 안에 다시 보거나 작성자 본인이 다시 보면 올리지 않아 잠그지 않고 읽기만 합니다. (23 이후) 글 작성은 회원을 잠근 뒤 게시판 행을 공유 잠금(`BoardRepository.findByCodeForShare`)으로 읽고(회원 → 게시판), 글 수정으로 게시판을 옮길 때는 글을 잠근 뒤 옮길 게시판을 공유 잠금으로 읽습니다(글 → 게시판). 관리자의 게시판 수정·삭제는 그 게시판 행만 쓰기 잠금으로 잠그므로, 게시판을 먼저 잠그고 회원·글을 잠그는 경로는 없습니다. PostgreSQL에서 게시판 행을 지울 때 FK 확인이 글을 `FOR KEY SHARE`로 훑지만(게시판 → 글), 쓰기 잠금 아래에서 글이 없음을 막 확인한 뒤라 잠그는 행이 없습니다(23 참고). (24 이후) 관리자의 글 고정·해제도 글을 잠그고 바꿉니다. 관리자 회원은 잠그지 않으므로 회원 → 글 순서와 엇갈리지 않고, 일괄 갱신이라 글의 `updatedAt`은 바뀌지 않습니다. (25 이후) 오래된 알림 정리는 알림만 한 번의 삭제로 지우고 글·회원은 잠그지 않습니다. 읽음 처리와 겹쳐도 읽음이 0행이 되어 404일 뿐입니다. (33 이후) 신고 자동 숨김은 신고와 같은 글 잠금 안에서 처리되지 않은 신고를 세고 일괄 갱신으로 숨김 시각(`hidden_at`)을 채우므로, 신고가 몰려도 숨김은 한 번만 기록됩니다. 기각도 글을 잠근 채 신고 처리와 숨김 해제를 함께 합니다. 일괄 갱신이라 글·댓글의 `updatedAt`은 바뀌지 않습니다.
- **회원 → 글 잠금 순서:** 회원을 가리키는 행을 만드는 쓰기(글 작성, 댓글 작성, 좋아요·취소, 스크랩·취소(18), 신고)와 탈퇴는 `MemberRepository.findByEmailForUpdate`로 회원을 먼저 잠근 뒤 글을 잠급니다(10). 탈퇴와 겹친 요청은 401이 되어 탈퇴한 회원의 데이터가 남지 않고, 운영 DB에서 FK 확인 잠금과 순서가 엇갈려 교착하지도 않습니다. 반대 순서(글 → 회원)로 잠그는 경로는 없습니다. (13 이후) 관리자의 역할 변경은 대상 회원 행만 잠급니다. (18 이후) 탈퇴는 스크랩도 지우지만, 스크랩은 글에 수가 없어 글을 잠그지 않습니다. (20 이후) 글·댓글 작성 속도 제한은 이 회원 잠금 안에서 확인·기록하므로, 같은 회원이 동시에 보낸 작성도 한도까지만 저장됩니다. (21 이후) 정지 여부도 이 회원 잠금 안에서 확인하므로 정지와 작성·신고가 겹쳐도 차례로 처리됩니다. 관리자의 정지·해제는 대상 회원 행만 잠급니다. (22 이후) 댓글 작성은 글을 잠근 채 알림을 넣지만, 알림의 받는 회원(`recipient_id`)에는 FK를 두지 않아 FK 확인이 받는 회원 행을 잠그지 않습니다(글 → 회원 순서가 생기지 않음, 22 참고). 탈퇴는 받은 알림도 지웁니다. 다만 받는 회원은 잠그지 않으므로, 댓글 작성과 받는 회원의 탈퇴가 정확히 겹치면 탈퇴한 회원의 알림이 남을 수 있습니다(보이지 않는 데이터, 22의 "남는 한계"). (26 이후) 정지한 관리자 id(`suspended_by_id`)에는 FK를 두지 않아, 정지가 관리자 회원 행을 잠그지 않습니다. 정지 회원 목록은 조회라 잠그지 않습니다. (29 이후) 이메일 인증 여부도 이 회원 잠금 안에서 정지 확인 바로 뒤에 확인합니다(작성·신고만). (30 이후) 회원 차단·해제는 차단하는 회원 행만 잠그고(회원 → 차단 행) 대상 회원은 잠그지 않습니다. 대상 회원(`blocked_id`)에는 FK를 두지 않아, 서로 동시에 차단해도 FK 확인이 상대 회원 행을 기다려 교착하지 않습니다(30 참고). 탈퇴는 양쪽 방향의 차단을 지우고, 댓글 작성의 알림은 받는 회원의 차단 여부를 잠그지 않고 읽습니다(차단과 정확히 겹치면 알림 하나가 생길 수 있고 허용함, 30 참고).
- **회원 → 리프레시 토큰 잠금 순서(12):** 리프레시 토큰 재발급은 회원을 먼저 잠근 뒤 토큰을 갱신·추가하고, 비밀번호 변경·탈퇴도 회원을 잠근 뒤 토큰을 폐기합니다. 로그아웃은 회원을 잠그지 않고 토큰 행만 갱신합니다. (28 이후) 비밀번호 재설정도 같은 순서입니다: 메일 요청은 이메일로 회원을 잠근 뒤 이전 토큰을 지우고 새 토큰(`member_token`)을 저장하고, 재설정은 토큰으로 회원 id만 읽은 뒤 회원을 잠그고 토큰 행을 쓰기 잠금으로 다시 읽어(회원 → 토큰) 사용 처리한 다음 리프레시 토큰을 폐기합니다. 같은 토큰으로 동시에 와도 한 번만 성공합니다. 매일 5시의 만료·사용 토큰 정리는 회원을 잠그지 않고 토큰 행만 한 번에 지웁니다. (29 이후) 이메일 인증도 같은 순서입니다: 가입은 같은 트랜잭션에서 새 회원의 인증 토큰을 저장하고(새 행이라 잠그지 않음), 다시 받기는 이메일로 회원을 잠근 뒤 이전 인증 토큰을 지우고 새 토큰을 저장하고, 인증 확인은 재설정과 같게 회원 → 토큰 순서로 잠근 뒤 사용 처리하고 인증 시각을 채웁니다. 탈퇴와 겹치면 차례로 처리되고 탈퇴가 먼저면 400입니다. (32 이후) 이메일 변경도 같은 순서입니다: 요청은 이메일로 회원을 잠근 뒤 이전 변경 토큰을 지우고 새 토큰을 저장하고, 확인은 회원 → 토큰 순서로 잠근 뒤 사용 처리하고 이메일을 바꾼 다음 리프레시 토큰을 폐기하고 남은 재설정 토큰을 지웁니다. 비밀번호 변경·재설정도 회원을 잠근 뒤 대기 중인 변경 토큰을 지웁니다. 두 회원이 같은 새 이메일로 동시에 확인하면 서로 다른 회원 행을 잠그므로 교착하지 않고, 이메일 unique 제약에서 늦은 쪽이 409입니다.
- **연쇄 삭제:** 글을 지우면 댓글·좋아요·신고는 FK의 `ON DELETE CASCADE`(`@OnDelete`)로 DB가 함께 지웁니다. (15 이후) 답글이 부모 댓글을 가리키는 `parent_id`도 `ON DELETE CASCADE`라, 같은 글의 댓글끼리 가리키는 FK가 글 삭제를 막지 않습니다. (17 이후) 댓글 신고(`comment_report`)도 댓글을 가리키는 FK의 `ON DELETE CASCADE`라 댓글이나 글을 지우면 함께 지워지고, 답글이 있어 삭제 표시만 되면 처리됨으로 바뀝니다. (18 이후) 스크랩(`bookmark`)도 글 FK의 `ON DELETE CASCADE`로 함께 지워집니다. (22 이후) 알림(`notification`)도 글·댓글 FK의 `ON DELETE CASCADE`로 함께 지워지고, 답글이 있어 삭제 표시만 되는 댓글은 서비스가 그 댓글의 알림을 지웁니다. (23 이후) 글의 `board_id` FK는 `ON DELETE CASCADE`가 없고, 글이 있는 게시판의 삭제는 409입니다.
- **늦게 온 요청:** 이미 삭제된 대상에 늦게 도착한 요청은 404입니다(01 참고).
- `spring.jpa.open-in-view`는 끕니다. DTO 변환은 서비스 트랜잭션 안에서 끝냅니다.

로컬에서 Gradle을 돌리려면 `JAVA_HOME`이 JDK 17을 가리켜야 합니다(예: `~/.jdks/graalvm-jdk-17.0.12`).
