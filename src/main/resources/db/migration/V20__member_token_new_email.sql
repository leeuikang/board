-- 이메일 변경(docs/32): 바꿀 이메일을 변경 토큰과 함께 둔다. 다른 종류(재설정·인증)는 null이다.
-- 확인할 때 이 값으로 회원 이메일을 바꾸고, 다시 요청하면 이전 토큰 행과 함께 지워진다.
alter table member_token add column new_email varchar(255);
