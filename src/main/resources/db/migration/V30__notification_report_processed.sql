-- 신고 처리 완료 알림(docs/45). 글·댓글·처리한 관리자를 가리키지 않고, 받는 회원 자신의 신고 정보만 담는다.
-- 승인하면 글·댓글이 지워지므로 글을 가리키면 알림도 함께 지워지고, 기각한 글만 가리키면 결과가 드러난다.
alter table notification alter column post_id drop not null;
alter table notification alter column actor_id drop not null;
alter table notification add column report_target varchar(20);
alter table notification add column report_reason varchar(20);
alter table notification add column reported_at timestamp(6);
