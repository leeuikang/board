-- 고정 공지(docs/24). 관리자가 고정한 시각이고, null이면 고정되지 않은 글이다. 고정 공지는 이 시각 최신순이다.
alter table post add column pinned_at timestamp(6);

-- 고정 공지 조회용. 고정된 글은 적고 대부분 null이다.
create index idx_post_pinned_at on post (pinned_at);
