-- 글의 제목·본문을 마지막으로 고친 시각(docs/49). 고친 적 없으면 null. 수정 이력(V23)을 남기는 수정과 같은 기준이다.
-- 이미 이력이 있는 글은 마지막 이력의 시각으로 채운다.
alter table post add column edited_at timestamp(6);
update post set edited_at = (select max(r.created_at) from post_revision r where r.post_id = post.id)
where exists (select 1 from post_revision r where r.post_id = post.id);
