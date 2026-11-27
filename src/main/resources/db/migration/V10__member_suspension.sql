-- 관리자의 회원 정지(docs/21). suspended가 참이고 suspended_until이 null이면 영구 정지,
-- 값이 있으면 그 시각까지 정지다(지나면 값이 남아 있어도 정지가 아니다).
alter table member add column suspended boolean default false not null;
alter table member add column suspended_until timestamp(6) with time zone;
alter table member add column suspension_reason varchar(200);
