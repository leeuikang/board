-- 신고 자동 숨김(docs/33). 처리되지 않은 신고가 기준 수에 이르러 숨긴 시각이고, null이면 보인다.
-- 관리자가 신고를 기각하면 다시 null이 된다. 목록은 hidden_at is null 조건으로 숨긴 글을 뺀다(대부분 null이라 인덱스는 두지 않음).
alter table post add column hidden_at timestamp(6);
alter table comment add column hidden_at timestamp(6);
