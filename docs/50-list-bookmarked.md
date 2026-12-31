# 50. 글 목록의 내가 스크랩한 표시

46에서 글 목록에 내가 좋아요를 눌렀는지(`liked`)를 넣었지만, 내가 스크랩했는지(`bookmarked`)는 "범위 밖"으로 두었습니다(46 결정). 목록 화면에서도 스크랩 버튼을 눌린 상태로 그릴 수 있도록 글 목록에 `bookmarked`를 더합니다. 44의 글 상세 `bookmarked`, 46의 목록 `liked`와 같은 방식입니다. 새 엔드포인트는 없습니다.

| 대상 | 지금 | 바꿀 내용 |
| --- | --- | --- |
| 게시글 목록·검색 `GET /api/posts` (05·23) | 글 요약에 `liked`까지 | 글마다 `bookmarked` 추가 |
| 인기 글 `GET /api/posts/popular` (34·47) | 같음 | 같음 |
| 회원 글 목록 `GET /api/members/{id}/posts` (27) | 같음 | 같음 |
| 내 글 목록 `GET /api/members/me/posts` (06) | 같음 | 같음 |
| 고정 공지 `GET /api/posts/notices` (24) | 같음(46부터 로그인 정보를 읽음) | 같음 |
| 내 스크랩 목록 `GET /api/members/me/bookmarks` (18) | `liked`까지 | 바꾸지 않음(늘 `true`라 46에서 넣지 않기로 함) |

## 규칙

- **값:** 로그인한 내가 그 글을 스크랩했으면 `true`, 로그인하지 않았으면 `false`입니다(44·46과 같음).
- **로그인 정보:** 46에서 `liked`에 쓰는 `viewerEmail`(내 글 목록은 본인 이메일)을 그대로 씁니다. 🔒 표시는 바뀌지 않습니다.
- **숨긴 글:** 내 글 목록에 나오는 신고로 숨긴 글(33)도 실제 값을 보여 줍니다(44·46과 같음).
- **필드 위치:** 글 요약(`PostSummaryResponse`)의 `liked` 바로 뒤에 둡니다(44의 글 응답에서 `liked`·`bookmarked` 순서와 맞춤).
- **인덱스:** `bookmark`의 `(post_id, member_id)` unique 제약이 인덱스를 겸하므로 새 마이그레이션은 없습니다(44와 같음).
- **잠그지 않음:** 읽기만 합니다(00의 동시 요청 처리). 스크랩과 겹치면 어느 쪽 값이 보일지는 정하지 않습니다(44와 같음).

## 미정 → 결정

**미정 → 결정:** 내가 스크랩한 글을 어떻게 읽을지.
- (가) 46의 `liked`처럼 페이지의 글 id로 내가 스크랩한 글을 한 번 더 읽습니다(`BookmarkRepository`에 `findBookmarkedPostIds`). 로그인했고 목록이 비어 있지 않을 때만 읽고, 글 수와 상관없이 일정합니다. 대신 로그인한 목록 조회는 비로그인보다 두 번 많아집니다(`liked`·`bookmarked`).
- (나) 좋아요와 스크랩을 한 쿼리로 읽습니다(두 테이블을 합친 쿼리, 글 id마다 두 값). 쿼리는 46과 같은 수로 남지만, 두 저장소에 걸친 쿼리를 새로 만들어야 합니다.
- **제안: (가).** 한 번 더 읽어도 글 수와 무관하고, 46과 같은 모양이라 단순합니다. 30의 쿼리 수 테스트(`BlockedContentServiceTest`)의 "비로그인보다 하나 많음"을 "둘 많음"으로 고칩니다. (결정: (나). 46과 같은 쿼리 수를 지키려고 한 쿼리로 합침. 아래 "구현 메모")

## 완료 기준

- [x] 로그인한 회원이 스크랩한 글만 목록·검색·인기 글(게시판별 포함)·회원 글 목록·내 글 목록·고정 공지에서 `bookmarked`가 `true`
- [x] 로그인하지 않은 요청은 모두 `false`
- [x] 내 글 목록의 숨긴 글도 실제 값을 보여 준다
- [x] 내 스크랩 목록의 응답은 바뀌지 않는다
- [x] 로그인한 회원의 목록 조회도 쿼리 수가 글 수와 상관없이 일정하다
- [x] `./gradlew test` 전체 통과

## 구현 메모

- **한 쿼리:** `PostRepository.findViewerReactions(email, postIds)`가 페이지의 글마다 `(postId, liked, bookmarked)` 한 줄(`ViewerReaction`)을 돌려줍니다. 두 값은 `post_like`·`bookmark`에 대한 `case when exists (...)`이고, 두 테이블 모두 `(post_id, member_id)` unique 제약이 인덱스를 겸합니다. 글을 기준으로 읽으므로 두 저장소 어느 쪽에도 속하지 않아 `PostRepository`에 둡니다.
- **쓰는 곳:** 46의 `liked`를 읽던 `PostService`의 목록 변환(목록·검색·인기 글·회원 글·내 글·고정 공지)이 이 쿼리로 바뀌었습니다. 로그인하지 않았거나 목록이 비면 읽지 않습니다. (60 이후) 팔로우한 회원의 글 목록도 같은 변환을 써서 `liked`·`bookmarked`가 들어갑니다([60](60-member-follow.md)). (61 이후) 내 구독 목록도 이 쿼리로 `liked`·`bookmarked`를 읽습니다([61](61-post-subscription.md)).
- **쿼리 수:** 로그인한 목록 조회는 46과 같이 비로그인보다 한 번 많습니다. 그래서 30의 쿼리 수 테스트(`BlockedContentServiceTest`)의 "하나 많음"은 그대로이고 주석만 고쳤습니다.
- **내 스크랩 목록:** 응답은 그대로이고(`bookmarked` 없음), `liked`는 지금처럼 `PostLikeRepository.findLikedPostIds`로 읽습니다.
