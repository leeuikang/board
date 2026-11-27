-- 정지 중에 탈퇴한 회원의 원래 이메일 해시(docs/21). 정지가 끝날 때까지 같은 이메일로 다시 가입하지 못하게 한다.
-- 탈퇴는 이메일을 익명화하므로(docs/08) 원문 대신 정규화한 이메일의 SHA-256(hex)만 둔다.
alter table member add column withdrawn_email_hash varchar(64);
create index idx_member_withdrawn_email_hash on member (withdrawn_email_hash);
