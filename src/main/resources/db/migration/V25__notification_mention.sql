-- 멘션 알림(docs/38). 글에서 부른 멘션은 댓글이 없으므로 comment_id를 비워 둔다.
alter table notification alter column comment_id drop not null;
