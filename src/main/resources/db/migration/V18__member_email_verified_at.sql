-- 이메일 인증(docs/29). null이면 미인증이고, 미인증 회원은 글·댓글 작성과 신고를 할 수 없다.
-- 이 단계 전에 가입해 이미 쓰던 회원은 막지 않도록 인증된 것으로 채운다(탈퇴한 회원도 함께 채우지만 쓰이지 않는다).
alter table member add column email_verified_at timestamp(6) with time zone;
update member set email_verified_at = current_timestamp;
