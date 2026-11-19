-- 비밀번호 변경·가입 시각을 시간대가 있는 절대 시각으로 저장한다(엔티티는 Instant).
-- 시간대 없는 timestamp를 서버 시간대로 바꿔 비교하면 서머타임이 끝나는 1시간 동안 어긋날 수 있다.
-- 기존 값은 DB 세션 시간대 기준으로 변환된다(옮길 운영 데이터는 아직 없다).
alter table member alter column credentials_changed_at set data type timestamp(6) with time zone;
