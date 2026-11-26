-- 대댓글(docs/15). parent_id가 null이면 최상위 댓글이다. 답글이 달린 댓글을 지우면 행은 남기고 deleted_at만 채운다.
alter table comment add column parent_id bigint;
alter table comment add column deleted_at timestamp(6);

-- 글을 지우면 댓글과 답글이 함께 지워진다. 같은 글의 댓글끼리 가리키므로 부모 삭제가 답글 삭제를 막지 않게 CASCADE를 둔다.
alter table comment add constraint fk_comment_parent foreign key (parent_id) references comment (id) on delete cascade;

create index idx_comment_parent_id on comment (parent_id);
