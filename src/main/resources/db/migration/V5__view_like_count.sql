-- 조회수와 좋아요 수 컬럼(docs/14). 좋아요 수는 좋아요·취소·탈퇴 때 함께 바꾸고(글을 잠근 채로), 정렬에 쓴다.
alter table post add column view_count bigint default 0 not null;
alter table post add column like_count bigint default 0 not null;

-- 기존 좋아요 수로 채운다
update post set like_count = (select count(*) from post_like l where l.post_id = post.id);

-- 정렬은 값이 같으면 id 큰 순이다
create index idx_post_like_count_id on post (like_count, id);
create index idx_post_view_count_id on post (view_count, id);
