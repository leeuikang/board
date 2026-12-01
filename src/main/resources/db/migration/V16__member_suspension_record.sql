-- 정지 회원 목록(docs/26). 정지한(마지막으로 다시 정지한) 시각과 관리자. 해제·탈퇴하면 지운다. 이전에 정지된 회원은 null이다.
-- suspended_by_id에는 FK를 두지 않는다: FK 확인이 관리자 회원 행을 잠가 잠금 순서가 늘지 않게 한다(docs/26).
alter table member add column suspended_at timestamp(6) with time zone;
alter table member add column suspended_by_id bigint;

-- 지금 정지 중인 회원을 끝 시각으로 거르고 정렬한다
create index idx_member_suspension on member (suspended, suspended_until);
