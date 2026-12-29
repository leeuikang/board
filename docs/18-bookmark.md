# 18. 스크랩 (북마크)

회원이 나중에 다시 볼 글을 저장하고, 저장한 글을 모아 볼 수 있게 합니다.
좋아요(07)와 구조가 같습니다. 다른 점은 남에게 보이는 수가 없고, 본인만 목록을 본다는 것입니다.

| 기능 | 메서드 | URL | 성공 | 실패 |
| --- | --- | --- | --- | --- |
| 스크랩 | POST | /api/posts/{id}/bookmarks | 204 | 401, 404 |
| 스크랩 취소 | DELETE | /api/posts/{id}/bookmarks | 204 | 401, 404 |
| 내 스크랩 목록 | GET | /api/members/me/bookmarks?page=&size= | 200 + 페이지 (스크랩한 최신순) | 400 페이지 값, 401 |

## 규칙

- 한 회원은 한 글을 한 번만 스크랩합니다(`unique(post_id, member_id)`). 이미 스크랩한 글을 다시 스크랩하거나, 스크랩하지 않은 글을 취소해도 204입니다(07과 같은 멱등).
- 스크랩·취소는 **회원 → 글** 순서로 잠급니다(10). 글 삭제·탈퇴와 겹쳐도 지워진 글이나 탈퇴한 회원의 스크랩이 남지 않습니다.
- 글을 지우면 스크랩도 함께 지워집니다(FK `ON DELETE CASCADE`).
- 내 스크랩 목록은 06의 내 글 목록과 같은 글 요약(`PostSummaryResponse`)에 스크랩한 시각을 더해 보여줍니다. 스크랩한 시각 최신순입니다. (23 이후) 글 요약에 `board`가 들어갑니다.
- 자기 글도 스크랩할 수 있습니다.

## 결정

- **탈퇴하면 스크랩을 지운다.** `MemberService.withdraw`에서 좋아요를 지운 뒤 `BookmarkRepository.deleteByMemberId`로 지운다. 스크랩은 글에 수가 없어 좋아요와 달리 글을 잠그지 않는다. 회원을 먼저 잠그므로 탈퇴 중에 새 스크랩이 생기지 않는다.
- 글 응답에 **`bookmarked`를 넣지 않는다**(07의 `liked`와 같음). **스크랩 수도 보여주지 않는다.** (44 이후) 글 상세·작성·수정 응답에 `bookmarked`가 들어갑니다. 스크랩 수는 여전히 보여주지 않습니다([44](44-my-reactions.md)). (50 이후) 글 목록(목록·검색·인기 글·회원 글·내 글·고정 공지)에도 `bookmarked`가 들어갑니다. 내 스크랩 목록에는 넣지 않습니다([50](50-list-bookmarked.md)).
- 저장은 새 테이블 `bookmark`(`V9__bookmark.sql`). `unique(post_id, member_id)`, 글 FK `ON DELETE CASCADE`, 목록용 인덱스 `(member_id, id)`.
- 코드는 `post/` 패키지(`Bookmark`·`BookmarkRepository`·`BookmarkService`·`BookmarkController`)에 두고, 내 스크랩 목록은 06의 내 글·댓글 목록과 같은 `MyActivityController`에 둔다.
- 내 스크랩 목록 응답: `{id, title, author, likeCount, commentCount, viewCount, createdAt, updatedAt, bookmarkedAt}`(글 요약 + 스크랩한 시각). 글과 작성자를 함께 읽어 쿼리 수가 일정하다. 스크랩한 최신순(스크랩 id 큰 순). (27 이후) `author` 뒤에 `authorId`(탈퇴한 작성자면 null)가 들어갑니다. (23 이후) `id` 뒤에 `board`(`{code, name, adminOnly}`)가 들어갑니다. (46 이후) 끝(`bookmarkedAt` 뒤)에 내가 좋아요했는지 `liked`가 들어갑니다(46). (49 이후) `updatedAt` 뒤(`bookmarkedAt` 앞)에 제목·본문을 마지막으로 고친 시각 `editedAt`(고친 적 없으면 null)이 들어갑니다(49). (53 이후) `authorId` 뒤에 작성자의 프로필 이미지 주소 `authorImageUrl`(없으면 null)이 들어갑니다(53). (59 이후) `liked` 뒤에 `tags`가 들어갑니다([59](59-post-tag.md)).
- 페이지 범위는 다른 목록과 같다(`page` 0–10,000,000, `size` 1–100, 벗어나면 400).

- (33 이후) 신고로 숨긴 글은 스크랩 목록에서 빠집니다(스크랩 행은 그대로, 숨김이 풀리면 다시 보임)(33).

## 완료 기준

- [x] 스크랩·취소·내 스크랩 목록이 위 표대로 응답한다
- [x] 같은 글을 두 번 스크랩해도 한 번만 저장되고, 취소는 멱등이다
- [x] 내 스크랩 목록은 내 것만, 스크랩한 최신순으로 나온다
- [x] 글을 지우면 스크랩도 지워진다
- [x] 정한 경우: 탈퇴하면 스크랩이 지워진다
- [x] 글 삭제와 스크랩이 겹쳐도 500이 아니고 지워진 글의 스크랩이 남지 않는다 (동시성 테스트)
- [x] `./gradlew test` 전체 통과
