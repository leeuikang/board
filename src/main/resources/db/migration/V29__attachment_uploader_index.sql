-- 회원의 붙지 않은 파일 수(uploader_id = ? and post_id is null)를 올릴 때마다 센다(docs/43).
-- H2는 외래 키에 인덱스를 만들지만 PostgreSQL은 만들지 않으므로 직접 둔다.
create index idx_attachment_uploader_post on attachment (uploader_id, post_id);
