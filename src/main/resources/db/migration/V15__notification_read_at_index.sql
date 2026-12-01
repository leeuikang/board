-- 오래된 알림 정리(docs/25): delete ... where read_at < :기준 이 테이블 전체를 훑지 않도록
create index idx_notification_read_at on notification (read_at);
