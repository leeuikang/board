# 25. 오래된 알림 정리

22의 알림은 지우지 않아 계속 쌓입니다. 읽은 지 오래된 알림을 예약 작업으로 지웁니다. 22에서 "범위 밖"으로 둔 항목입니다.
새 엔드포인트는 없습니다.

## 규칙

- 매일 한 번(새벽) 예약 작업이 **읽은 지 30일이 지난 알림**을 지웁니다(아래 결정). 안 읽은 알림은 지우지 않습니다(아래 결정).
- 보관 기간과 실행 시각은 설정으로 둡니다(`board.notification.read-retention=30d`, `board.notification.cleanup-cron`). 테스트는 기간을 짧게 두거나 서비스 메서드를 기준 시각으로 직접 부릅니다.
- 한 번의 `delete ... where read_at < :기준` 쿼리로 지웁니다. 알림 한 행씩 읽지 않습니다.
- **예약 작업 켜기:** 지금 `@EnableScheduling`은 JWT 모드 설정(`JwtAuthConfig`, 리프레시 토큰 정리)에만 있어 세션 모드에서는 예약 작업이 돌지 않습니다. 공통 설정으로 옮깁니다. 리프레시 토큰 정리는 지금처럼 JWT 모드에서만 돌게 유지합니다(빈이 JWT 모드에만 있음). (구현 후 → 아래 결정 참고)
- 서버가 여러 대면 각 서버가 같은 삭제를 실행하지만, 지울 대상이 같아 결과는 같습니다(멱등). 별도 잠금(ShedLock 등)은 두지 않습니다.
- **잠금:** 알림만 지우고 글·회원은 잠그지 않습니다. 읽음 처리(22, 한 번의 update)와 겹쳐도 읽음은 0행이 되어 404일 뿐 500이 아닙니다.

## 미정

**미정 → 결정:** 보관 기간. **제안(결정: 제안대로):** 읽은 알림 30일.

**미정 → 결정:** 안 읽은 알림도 아주 오래되면 지울지. **제안(결정: 제안대로):** 지우지 않는다. 사용자가 아직 보지 않은 알림이고, 수는 받는 회원의 활동에 비례해 작습니다. 필요하면 기간(예: 180일)만 설정으로 더합니다.

**미정 → 결정:** 지운 개수를 로그로 남길지. **제안(결정: 제안대로):** 지운 개수가 0보다 크면 INFO 로그 한 줄(보안 로그 아님).

## 결정

- **보관 기간: 읽은 알림 30일**(`board.notification.read-retention=30d`). 읽은 시각이 기준 시각(지금 − 30일)보다 이전인 알림만 지웁니다.
- **안 읽은 알림: 지우지 않습니다.**
- **로그: 지운 개수가 0보다 크면 INFO 한 줄**(`NotificationService` 로거, 보안 로그 아님).
- **실행 시각: 매일 새벽 4시 30분**(`board.notification.cleanup-cron=0 30 4 * * *`). 리프레시 토큰 정리(4시)와 겹치지 않게 둡니다.
- **인덱스 추가(결정):** `V15__notification_read_at_index.sql`로 `read_at`에 인덱스를 둡니다. 삭제가 테이블 전체를 훑지 않게 하기 위해서입니다.
- **구현:** `NotificationService.deleteOldRead()`(`@Scheduled`)가 `deleteOldRead(now)`를 부르고, `NotificationRepository.deleteReadBefore`가 한 번의 `delete`로 지웁니다. `@EnableScheduling`은 `JwtAuthConfig`에서 공통 `SchedulingConfig`로 옮겼습니다. (28 이후) 같은 `SchedulingConfig` 아래에서 만료·사용된 메일 토큰 정리(`PasswordResetService.deleteUnusableTokens`, 매일 5시, `board.member-token.cleanup-cron`)도 돕니다. (40 이후) 관리자 작업 기록 정리(`AdminAuditLogService.deleteOld`, 매일 4시 45분, `board.admin-audit-log.cleanup-cron`, 남긴 지 365일 `board.admin-audit-log.retention`)도 같은 설정 아래에서 돌고, 회원·글은 잠그지 않습니다. (42 이후) 고아 첨부 정리(`AttachmentService.deleteOrphans`, 매시간 15분, `board.attachment.cleanup-cron`, 글에 붙지 않은 채 24시간 `board.attachment.orphan-ttl`)도 같은 설정 아래에서 돌고, 지울 첨부 행만 잠근 뒤 커밋되면 디스크 파일을 지웁니다(42). (57 이후) 처리된 지 90일(`board.message-report.content-retention`)이 지난 쪽지 신고의 내용 정리(`MessageReportService.clearOldContent`, 매일 5시 15분, `board.message-report.cleanup-cron`)도 같은 설정 아래에서 돌고, 행은 지우지 않고 쪽지 내용과 신고 설명만 비웁니다(57).

## 완료 기준

- [x] 읽은 지 보관 기간이 지난 알림만 지워지고, 기간 안의 알림과 안 읽은 알림은 남는다
- [x] 세션 모드에서도 예약 작업이 등록된다 (리프레시 토큰 정리는 JWT 모드에서만)
- [x] 보관 기간·실행 시각을 설정으로 바꿀 수 있다
- [x] `./gradlew test` 전체 통과
