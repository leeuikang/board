# 11. 운영 DB 전환

H2 내장 DB에서 운영용 DB로 옮깁니다. 새 엔드포인트는 없고, API 동작도 바뀌지 않아야 합니다.
지금까지 문서마다 "H2 전제"로 남겨 둔 한계(잠금·시각 정밀도·검색)를 실제 DB에서 다시 확인하는 단계입니다.

| 항목 | 지금 | 바꿀 내용 |
| --- | --- | --- |
| DB | H2 내장, 재시작하면 초기화 | 운영 DB(아래 미정) + 데이터 유지 |
| 스키마 | Hibernate가 엔티티로 자동 생성(create-drop) | 마이그레이션 도구(Flyway)의 SQL로 관리, Hibernate는 `ddl-auto=validate`로 검사만 |
| 접속 정보 | 없음 | 환경변수로 지정. **기본값 없음**(JWT 키와 같은 방식, 없으면 시작 실패) |
| 로컬 실행 | H2 | 미정(아래). 운영 설정은 `prod` 프로필로 분리 |
| 테스트 | H2 | 미정(아래). 최소한 DB에 의존하는 테스트는 실제 DB에서 돌린다 |

## DB를 바꾸면 달라지는 것

지금 코드가 H2라서 문제없던 곳입니다. 구현할 때 하나씩 확인합니다.

- **글 본문(`@Lob`) 매핑과 검색.** `Post.content`는 `@Lob`이고, 검색은 `lower(cast(p.content as String))`로 비교합니다(05). (결정) `Post.content`는 PostgreSQL에서 `oid`가 되지 않도록 `@Lob` 대신 `text` 컬럼(`columnDefinition = "text"`)으로 매핑했습니다.
  - PostgreSQL에서 Hibernate는 `@Lob String`을 `oid`(대용량 객체)로 매핑할 수 있어, `lower()`·`like` 검색이 깨질 수 있습니다. 이 경우 `text` 컬럼으로 매핑을 바꾸고 cast도 정리합니다.
  - MySQL은 `longtext`가 되어 그대로 동작할 가능성이 높습니다. 어느 쪽이든 검색 테스트(대소문자, 와일드카드 이스케이프, 긴 본문 뒷부분)로 확인합니다.
- **외래키 확인 잠금.** H2는 FK를 확인할 때 부모 행을 잠그지 않습니다(00). 운영 DB는 공유 잠금을 겁니다. 10에서 "회원 → 글" 순서로 맞춰 두었으므로 교착이 없어야 하고, 이 단계에서 동시성 테스트로 처음 실제로 확인합니다.
- **잠금 대기 후 다시 읽기.** 탈퇴와 겹친 요청은 회원 행 잠금을 기다린 뒤 "이메일이 바뀌어 회원이 없음"(401)이 되어야 합니다(08·10). PostgreSQL(READ COMMITTED)은 잠금을 얻은 뒤 조건을 다시 확인합니다. MySQL(기본 REPEATABLE READ)도 잠금 읽기는 최신 값을 읽지만, 없는 행을 잠글 때 간격 잠금(gap lock)이 걸려 동시 가입 등을 잠시 막을 수 있습니다.
- **교착·잠금 실패 응답.** 운영 DB는 교착을 감지하면 한쪽 트랜잭션을 실패시킵니다. 지금은 이런 예외가 500이 됩니다. 정한 잠금 순서로 교착이 없어야 하지만, 생기면 어떻게 응답할지 정합니다(아래 미정).
- **시각 정밀도.** 08·10의 "토큰·세션 발급 시각 ≥ 기준 시각" 비교는 시각 컬럼이 초 미만까지 저장된다는 전제입니다. PostgreSQL `timestamp`(마이크로초)는 그대로 맞고, MySQL은 `datetime(6)`으로 만들어야 합니다(`datetime`은 초 단위로 반올림).
- **예약어.** MySQL 8에서 `member`는 예약어입니다(`MEMBER OF`). 테이블 이름을 바꾸거나 따옴표로 감싸야 합니다. PostgreSQL은 문제없습니다.
- **연쇄 삭제(`@OnDelete`).** 지금은 Hibernate가 `ON DELETE CASCADE`를 만들어 줍니다. 마이그레이션 SQL에도 반드시 같은 FK 옵션을 적습니다. 빠지면 글 삭제가 FK 오류(500)가 됩니다.
- **기존 대문자 이메일(09 미정).** 옮길 운영 데이터가 없으므로(H2는 재시작하면 비워짐) 마이그레이션은 필요 없습니다. 대신 이메일 컬럼에 "소문자만"이라는 제약을 둘지 정합니다(선택).

## 테스트에 미치는 영향

- 지금 테스트는 Spring 컨텍스트마다 별도의 H2 DB를 씁니다. 실제 DB 하나를 같이 쓰면 테스트끼리 데이터가 섞입니다. 전체 개수를 세는 테스트(예: `findAll()`의 크기, 페이지 수)는 다른 테스트가 남긴 데이터 때문에 깨질 수 있습니다.
- `@DataJpaTest`는 기본으로 내장 DB로 바꿔 끼웁니다. 실제 DB로 돌리려면 `@AutoConfigureTestDatabase(replace = NONE)`이 필요합니다.
- 실패 횟수(09)는 메모리에 있어 DB와 무관합니다. 이 단계에서 옮기지 않습니다.

## 전제

이 PC에는 Docker와 DB가 설치되어 있지 않습니다. 아래 중 하나가 필요합니다.
- Docker Desktop 설치 → 로컬 실행은 `docker compose`, 테스트는 Testcontainers로 DB를 자동으로 띄웁니다. (제안)
- DB를 PC에 직접 설치 → 테스트용 DB·계정을 미리 만들어 두어야 합니다.

## 미정

**미정:** 어떤 DB로 옮길지. **제안: PostgreSQL.** 위의 간격 잠금·예약어 문제가 없고, 기본 격리 수준(READ COMMITTED)이 지금 코드의 잠금 설계와 잘 맞습니다. MySQL을 고르면 `member` 테이블 이름, `datetime(6)`, 격리 수준을 함께 정해야 합니다.
**미정:** DB를 어떻게 띄울지(위 "전제"). Docker를 설치할 수 있는지.
**미정:** 테스트 DB 전략.
- (가) 모든 테스트를 실제 DB(Testcontainers)에서 돌린다. 가장 정확하지만 느려지고, 데이터가 섞이는 테스트를 고쳐야 합니다.
- (나) 대부분은 H2로 두고, DB에 의존하는 테스트(동시성, 검색, 마이그레이션 검증)만 실제 DB에서 돌린다. 빠르지만 H2용 스키마와 운영 스키마가 갈라질 수 있습니다(Flyway SQL을 H2에서도 돌려야 함).
**미정:** 로컬 실행(`bootRun`) 기본값을 H2로 둘지, 로컬도 실제 DB(`docker compose`)를 쓸지.
**미정:** 교착·잠금 시간 초과 예외(`PessimisticLockingFailureException` 등)의 응답. 500으로 두고 로그만 남길지, 잠시 후 다시 시도하라는 503 등으로 바꿀지.

## 완료 기준

- [ ] `prod` 프로필로 실제 DB에 붙어 시작되고, 접속 정보가 없으면 시작에 실패한다
- [ ] 스키마는 Flyway 마이그레이션으로 만들어지고, `ddl-auto=validate`가 통과한다(엔티티와 스키마가 일치)
- [ ] 글 삭제 시 댓글·좋아요가 DB의 `ON DELETE CASCADE`로 함께 지워진다
- [ ] 검색(대소문자 무시, 와일드카드 이스케이프, 긴 본문 뒷부분)이 실제 DB에서 통과한다
- [ ] 기존 동시성 테스트(글 삭제 경합, 탈퇴 경합)가 실제 DB에서 500 없이 통과한다
- [ ] 비밀번호 변경·재가입 뒤 이전 세션·토큰이 401이고, 직후 새로 로그인한 세션·토큰은 통과한다(시각 정밀도 확인)
- [ ] 앱을 재시작해도 데이터가 남는다
- [ ] `./gradlew test` 전체 통과

## 진행 상황 (결정·미검증)

- 로컬에서 실제 DB를 쓰려면 `docker compose up -d` 후 `prod` 프로필로 실행합니다(`docker-compose.yml` 주석 참고).
- 결정: **PostgreSQL**, 테스트는 **(나)** H2 + 실제 DB 테스트 일부(`*PostgresTest`, Testcontainers), 로컬 `bootRun`은 **H2 유지**. 운영은 `prod` 프로필(`BOARD_DB_URL`·`BOARD_DB_USERNAME`·`BOARD_DB_PASSWORD`).
- 이 PC에 Docker를 설치할 수 없어 `*PostgresTest`는 모두 건너뜁니다. 실제 DB에 대한 완료 기준은 Docker가 있는 환경에서 `./gradlew test`로 확인할 때까지 체크하지 않습니다.
- 확인한 것(H2): Flyway `V1__init.sql`로 스키마 생성 + `ddl-auto=validate` 통과, 기존 테스트 전체 통과. `prod` 프로필은 `BOARD_DB_URL`이 없으면 시작에 실패합니다(수동 확인).
- 검색의 `cast(p.content as String)`은 길이 없는 `varchar`로 렌더링되어 긴 본문이 잘리지 않습니다(H2에서 확인).
- 12에서 `V3__refresh_token.sql`(리프레시 토큰 테이블)이 추가되었습니다. V2(시간대 있는 시각)·V3도 H2에서만 확인했고, PostgreSQL 확인은 위 완료 기준과 함께 합니다.
- 15에서 `V6__comment_reply.sql`(댓글 `parent_id`·`deleted_at`, 자기 참조 FK `ON DELETE CASCADE`)이 추가되었습니다. H2에서만 확인했고, PostgreSQL 확인(`PostPostgresTest`의 답글 CASCADE 포함)은 위 완료 기준과 함께 합니다.
- 16에서 `V7__comment_count.sql`(글 `comment_count`와 정렬 인덱스, 기존 댓글로 채우기), 17에서 `V8__comment_report.sql`(댓글 신고 테이블, 댓글 FK `ON DELETE CASCADE`), 18에서 `V9__bookmark.sql`(스크랩 테이블, 글 FK `ON DELETE CASCADE`)이 추가되었습니다. 모두 H2에서만 확인했고, PostgreSQL 확인은 위 완료 기준과 함께 합니다.
- 21에서 `V10__member_suspension.sql`(회원 정지 여부·끝 시각(시간대 있는 시각)·사유)이 추가되었습니다. H2에서만 확인했고, PostgreSQL 확인은 위 완료 기준과 함께 합니다. `V11__withdrawn_email_hash.sql`(정지 중 탈퇴한 회원의 이메일 해시와 인덱스)도 같습니다.
- 22에서 `V12__notification.sql`(알림 테이블, 글·댓글 FK `ON DELETE CASCADE`, 받는 회원은 교착을 피하려고 FK 없음)이 추가되었습니다. H2에서만 확인했고, PostgreSQL 확인은 위 완료 기준과 함께 합니다. 실제 DB 동시성 테스트에 "받는 회원의 탈퇴(그 글에 좋아요한 상태)와 댓글 작성이 겹쳐도 교착·500이 없다"를 추가할 것.
- 23에서 `V13__board.sql`(게시판 테이블과 처음 게시판 NOTICE·FREE·QNA, 글 `board_id`(기존 글은 FREE)와 게시판별 정렬 인덱스)이 추가되었습니다. H2에서만 확인했고(`BoardMigrationTest`), PostgreSQL 확인은 위 완료 기준과 함께 합니다. 게시판 공유 잠금(`FOR SHARE`)은 H2에서 `FOR UPDATE`로 바뀌므로 `BoardDeleteConcurrencyPostgresTest`도 이때 확인합니다.
- 24에서 `V14__post_pinned.sql`(글 `pinned_at`(고정한 시각, null이면 고정 아님)과 인덱스)이 추가되었습니다. H2에서만 확인했고, PostgreSQL 확인은 위 완료 기준과 함께 합니다. 고정·해제와 글 삭제가 겹치는 경우(`PostPinConcurrencyIntegrationTest`)도 이때 실제 DB에서 확인합니다.
- 25에서 `V15__notification_read_at_index.sql`(알림 `read_at` 인덱스, 오래된 알림 정리용)이 추가되었습니다. H2에서만 확인했고, PostgreSQL 확인은 위 완료 기준과 함께 합니다.
- 26에서 `V16__member_suspension_record.sql`(회원 `suspended_at`·`suspended_by_id`(FK 없음)과 `(suspended, suspended_until)` 인덱스)이 추가되었습니다. H2에서만 확인했고, PostgreSQL 확인은 위 완료 기준과 함께 합니다.
- 28에서 `V17__member_token.sql`(메일 토큰 테이블 `member_token`, 회원 FK(ON DELETE 없음), `token_hash` 유일, `(member_id, type)`·`expires_at` 인덱스)이 추가되었습니다. H2에서만 확인했고, PostgreSQL 확인은 위 완료 기준과 함께 합니다. 같은 토큰으로 동시에 재설정하는 경우(`PasswordResetIntegrationTest`)도 이때 실제 DB에서 확인합니다.
- 30에서 `V19__member_block.sql`(회원 차단 테이블 `member_block`, `unique(blocker_id, blocked_id)`, 차단하는 회원 FK만 있고 대상 회원은 교착을 피하려고 FK 없음, `blocked_id` 인덱스)이 추가되었습니다. H2에서만 확인했습니다. PostgreSQL에서는 목록의 `not exists` 차단 조건(로그인한 요청과 `viewerEmail` null), 서로 동시에 차단해도 교착이 없는지(H2는 FK 확인에 잠그지 않아 잡지 못함), 목록 쿼리 계획(`EXPLAIN`)을 위 완료 기준과 함께 확인합니다.
- 13·14·29·32·33·35·36에서 `V4__admin_report`·`V5__view_like_count`·`V18__member_email_verified_at`·`V20__member_token_new_email`·`V21__report_auto_hide`·`V22__post_draft`·`V23__post_revision`이 추가되었습니다. 모두 H2에서만 확인했고, PostgreSQL 확인은 위 완료 기준과 함께 합니다.
- 결정: 교착·잠금 실패는 **500 유지**(정한 잠금 순서로 교착이 없어야 하므로 별도 매핑하지 않음), 이메일 소문자 CHECK 제약은 **두지 않음**(앱에서 소문자로 통일).
