-- 글의 댓글 수(docs/16). 댓글·답글 작성 때 늘리고 삭제·삭제 표시 때 줄이며(글을 잠근 채로), 정렬에 쓴다.
alter table post add column comment_count bigint default 0 not null;

-- 기존 댓글로 채운다. 삭제 표시된 댓글(deleted_at)은 세지 않는다.
update post set comment_count = (
    select count(*) from comment c where c.post_id = post.id and c.deleted_at is null);

-- 정렬은 값이 같으면 id 큰 순이다
create index idx_post_comment_count_id on post (comment_count, id);
