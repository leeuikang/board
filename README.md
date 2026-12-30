# board

Spring Boot 게시판 프로젝트.

게시글·댓글·회원 기능을 갖춘 JSON REST API입니다. 로컬 실행은 H2 내장 DB라 앱을 재시작하면 데이터가 초기화되고, 운영은 PostgreSQL(`prod` 프로필)을 씁니다.
단계별 상세 명세는 [`docs/`](docs/00-overview.md)에 있습니다.

## 진행 상황

57 / 61 단계 완료

| 단계 | 내용 | 상태 |
| --- | --- | --- |
| 01 | [공통 예외 처리](docs/01-common-exception.md) | ✅ 완료 |
| 02 | [게시글 CRUD + 페이지](docs/02-post.md) | ✅ 완료 |
| 03 | [댓글](docs/03-comment.md) | ✅ 완료 |
| 04 | [회원 + Security (세션/JWT)](docs/04-member.md) | ✅ 완료 |
| 05 | [게시글 검색](docs/05-post-search.md) | ✅ 완료 |
| 06 | [내 글·댓글 목록](docs/06-my-activity.md) | ✅ 완료 |
| 07 | [좋아요](docs/07-like.md) | ✅ 완료 |
| 08 | [회원 정보 수정·탈퇴](docs/08-member-update.md) | ✅ 완료 |
| 09 | [보안 보완](docs/09-security-hardening.md) | ✅ 완료 |
| 10 | [리뷰 후속 보완](docs/10-review-followups.md) | ✅ 완료 |
| 11 | [운영 DB 전환 (PostgreSQL)](docs/11-production-db.md) | 🟨 구현 완료, 실제 DB 확인 필요 (Docker) |
| 12 | [운영 보안 보완 (CORS·리프레시 토큰·보안 로그)](docs/12-production-security.md) | ✅ 완료 |
| 13 | [관리자 권한 + 신고](docs/13-admin-report.md) | ✅ 완료 |
| 14 | [조회수 + 정렬](docs/14-view-count-sort.md) | ✅ 완료 |
| 15 | [대댓글](docs/15-comment-reply.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 16 | [글 댓글 수 + 댓글순 정렬](docs/16-comment-count.md) | ✅ 완료 |
| 17 | [댓글 신고](docs/17-comment-report.md) | ✅ 완료 |
| 18 | [스크랩 (북마크)](docs/18-bookmark.md) | ✅ 완료 |
| 19 | [API 문서 (OpenAPI)](docs/19-api-docs.md) | ✅ 완료 |
| 20 | [글·댓글 작성 속도 제한](docs/20-write-rate-limit.md) | ✅ 완료 |
| 21 | [회원 정지 (관리자)](docs/21-member-suspension.md) | ✅ 완료 |
| 22 | [알림](docs/22-notification.md) | ✅ 완료 |
| 23 | [게시판 분리 (카테고리)](docs/23-board-category.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 24 | [고정 공지](docs/24-pinned-notice.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 25 | [오래된 알림 정리](docs/25-notification-cleanup.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 26 | [정지 회원 목록 (관리자)](docs/26-suspended-members.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 27 | [회원 글 목록 (공개)](docs/27-member-posts.md) | ✅ 완료 |
| 28 | [비밀번호 재설정 (메일)](docs/28-password-reset.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 29 | [이메일 인증](docs/29-email-verification.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 30 | [회원 차단](docs/30-member-block.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 31 | [조회수 중복 방지](docs/31-view-count-dedupe.md) | ✅ 완료 |
| 32 | [이메일 변경](docs/32-email-change.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 33 | [신고 자동 숨김](docs/33-report-auto-hide.md) | ✅ 완료 |
| 34 | [인기 글 (기간별)](docs/34-popular-posts.md) | ✅ 완료 |
| 35 | [임시 저장](docs/35-post-draft.md) | ✅ 완료 |
| 36 | [글 수정 이력](docs/36-post-revision.md) | ✅ 완료 |
| 37 | [댓글 좋아요](docs/37-comment-like.md) | ✅ 완료 |
| 38 | [멘션 알림](docs/38-mention.md) | ✅ 완료 |
| 39 | [알림 설정](docs/39-notification-settings.md) | ✅ 완료 |
| 40 | [관리자 작업 기록 (감사 로그)](docs/40-admin-audit-log.md) | ✅ 완료 |
| 41 | [신고 처리 확장 (승인)](docs/41-report-resolve.md) | ✅ 완료 |
| 42 | [이미지·파일 첨부](docs/42-attachment.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 43 | [첨부 한계 보완](docs/43-attachment-limits.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 44 | [내가 누른 좋아요·스크랩 표시](docs/44-my-reactions.md) | ✅ 완료 |
| 45 | [신고 처리 완료 알림](docs/45-report-result-notification.md) | ✅ 완료 |
| 46 | [글 목록의 내가 누른 좋아요 표시](docs/46-list-liked.md) | ✅ 완료 |
| 47 | [게시판별 인기 글](docs/47-board-popular-posts.md) | ✅ 완료 |
| 48 | [댓글 좋아요순 정렬](docs/48-comment-like-sort.md) | ✅ 완료 |
| 49 | [글 수정 여부 표시](docs/49-post-edited.md) | ✅ 완료 |
| 50 | [글 목록의 내가 스크랩한 표시](docs/50-list-bookmarked.md) | ✅ 완료 |
| 51 | [댓글 수정 여부 표시](docs/51-comment-edited.md) | ✅ 완료 |
| 52 | [붙지 않은 첨부 지우기](docs/52-attachment-delete.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 53 | [회원 프로필](docs/53-member-profile.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 54 | [투표](docs/54-poll.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 55 | [쪽지](docs/55-message.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 56 | [소셜 로그인 (구글·카카오)](docs/56-social-login.md) | 🟨 구현 완료, 실제 앱 확인 필요 (구글·카카오 앱 등록) |
| 57 | [쪽지 신고](docs/57-message-report.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 58 | [회원 검색](docs/58-member-search.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 59 | [태그](docs/59-post-tag.md) | ✅ 완료 (PostgreSQL 확인은 11과 함께) |
| 60 | [팔로우](docs/60-member-follow.md) | ⬜ 예정 |
| 61 | [글 구독 알림](docs/61-post-subscription.md) | ⬜ 예정 |

## 구현된 API

🔒 표시는 로그인이 필요한 요청입니다. 로그인하지 않고 요청하면 401을 돌려줍니다.

요청 본문·응답 필드·API별 오류 응답(상태 코드별 메시지 예시)은 로컬 실행 중 [Swagger UI](http://localhost:8080/swagger-ui.html)(`/swagger-ui.html`, OpenAPI JSON은 `/v3/api-docs`)에서 보고 직접 호출해 볼 수 있습니다. 로그인 없이 열리고, 운영(`prod` 프로필)에서는 꺼져 있습니다(19). 아래 표는 한눈에 보는 요약입니다.

| 기능 | 메서드 | 경로 | 성공 응답 |
| --- | --- | --- | --- |
| 회원 가입 | POST | /api/members | 201 (인증 메일 발송, 응답에 `emailVerified: false`, 정지 중에 탈퇴한 이메일은 정지가 끝날 때까지 403, 21) |
| 로그인 | POST | /api/auth/login | 200 (같은 이메일로 3번 연속 실패하면 5분간 429) |
| 토큰 재발급 (JWT 모드) | POST | /api/auth/refresh | 200 (리프레시 토큰 쿠키로 확인) |
| 로그아웃 | POST | /api/auth/logout | 204 |
| 소셜 로그인 시작 | GET | /api/auth/oauth2/{provider} | 302 제공자의 로그인 화면 (`provider`는 `google`·`kakao`, fetch가 아니라 페이지 이동, 모르거나 설정하지 않은 제공자는 404, 쓸 수 없는 연결 주소는 302 프론트엔드의 `error=link_expired`, 56) |
| 소셜 로그인 콜백 | GET | /api/auth/oauth2/{provider}/callback | 302 프론트엔드의 `/social-login` (`result` 또는 `error`를 붙임, [값 목록](docs/56-social-login.md#결정)) |
| 소셜 가입 마치기 | POST | /api/auth/oauth2/sign-up | 201 + 로그인과 같은 응답 (본문 `{nickname}`, `result=sign_up`으로 돌아온 브라우저에서 10분 안에. 기다리는 가입이 없거나 시간이 지났으면 400, 정지 중에 탈퇴한 이메일은 403, 그 사이 가입된 이메일은 409, 56) |
| 비밀번호 재설정 메일 요청 | POST | /api/auth/password-reset | 204 (본문 `{email}`, 가입되지 않은 이메일도 204, 같은 이메일로 1분에 1번·1시간에 5번까지, 넘으면 429) |
| 비밀번호 재설정 | POST | /api/auth/password-reset/confirm | 204 (본문 `{token, newPassword}`, 잘못되거나 만료·사용된 토큰은 400, 다른 기기의 로그인도 끊김, 소셜 계정 연결도 끊김, 56) |
| 이메일 인증 | POST | /api/auth/email-verification/confirm | 204 (본문 `{token}`, 로그인 없이 부름, 잘못되거나 만료·사용된 토큰은 400) |
| 이메일 변경 확인 | POST | /api/auth/email-change/confirm | 204 (본문 `{token}`, 로그인 없이 부름, 이메일이 바뀌고 인증되며 모든 로그인이 끊김, 잘못되거나 만료·사용된 토큰은 400, 그 사이 다른 회원이 쓰게 된 이메일은 409, 요청 뒤 정지됐거나 그 이메일이 정지 중에 탈퇴됐으면 403) |
| 내 정보 🔒 | GET | /api/members/me | 200 (`bio`·`profileImageUrl`(없으면 null, 53), `emailVerified`, 비밀번호를 정했는지 `passwordSet`(56), `suspended`·`suspendedUntil`·`suspensionReason` 포함, 정지 중이 아니면 false·null·null, 영구 정지는 `suspendedUntil`이 null) |
| 닉네임·자기소개 수정 🔒 | PATCH | /api/members/me | 200 (본문 `{nickname, bio}` 중 보낸 필드만 바꿈, 둘 다 없으면 400, `bio`는 200자까지이고 비우면 null, 정지 중이면 403, 21·53) |
| 회원 검색 🔒 | GET | /api/members?q=&size=10 | 200 `[{id, nickname, profileImageUrl}]` (닉네임 부분 일치, 똑같은 것·앞부분이 같은 것부터. `id`는 `mentionIds`와 쪽지의 `recipientId`에 씀. 나·내가 차단한 회원·탈퇴한 회원은 나오지 않음, 58) |
| 회원 프로필 | GET | /api/members/{id} | 200 `{id, nickname, bio, profileImageUrl, joinedAt, postCount, commentCount, blocked}` (`id`는 응답의 `authorId`, 없는 회원·탈퇴한 회원은 404, 53) |
| 프로필 이미지 올리기·바꾸기 🔒 | PUT | /api/members/me/profile-image | 200 `{profileImageUrl}` (multipart의 `file`, 형식은 파일 올리기와 같음. 빈 파일·다른 형식은 400, 2MB를 넘으면 413, 정지·이메일 미인증은 403, 파일 올리기와 합쳐 1분에 10개를 넘으면 429, 53) |
| 프로필 이미지 지우기 🔒 | DELETE | /api/members/me/profile-image | 204 (이미지가 없어도 204, 정지 중에도 됨) |
| 프로필 이미지 받기 | GET | /api/members/{id}/profile-image | 200 + 이미지 (없는 회원·탈퇴한 회원·이미지 없음은 404) |
| 인증 메일 다시 받기 🔒 | POST | /api/members/me/email-verification | 204 (이미 인증했으면 메일 없이 204, 가입 메일 포함 1분에 1번·1시간에 5번까지, 넘으면 429) |
| 이메일 변경 요청 🔒 | POST | /api/members/me/email-change | 204 (본문 `{newEmail, password}`, 새 이메일로 확인 링크 발송, 비밀번호 틀림·지금 이메일과 같음은 400, 현재 비밀번호를 3번 연속 틀리면 로그인처럼 5분간 429, 이미 가입된 이메일은 409, 정지된 회원·정지 중에 탈퇴한 이메일은 403, 1분에 1번·1시간에 5번까지, 넘으면 429) |
| 연결된 소셜 계정 목록 🔒 | GET | /api/members/me/social-accounts | 200 `[{provider, linkedAt}]` (56) |
| 소셜 계정 연결 시작 🔒 | POST | /api/members/me/social-accounts/{provider} | 200 `{url}` (본문 `{password}`, 브라우저를 `url`로 이동, 5분 동안 한 번만, 이 응답의 쿠키가 있는 브라우저에서만 열림. 비밀번호 틀림은 400, 모르거나 설정하지 않은 제공자는 404, 그 제공자를 이미 연결했으면 409, 현재 비밀번호를 3번 연속 틀리면 로그인처럼 5분간 429, 56) |
| 소셜 계정 연결 해제 🔒 | DELETE | /api/members/me/social-accounts/{provider} | 204 (모르는 제공자·연결하지 않았으면 404, 비밀번호를 정하지 않았으면 409, 56) |
| 비밀번호 변경 🔒 | PUT | /api/members/me/password | 204 (다른 기기의 로그인도 끊김, 요청해 둔 이메일 변경 링크와 소셜 계정 연결 주소(56)도 무효, 현재 비밀번호를 3번 연속 틀리면 로그인처럼 5분간 429) |
| 탈퇴 🔒 | DELETE | /api/members/me | 204 (본문에 비밀번호, 글·댓글은 "탈퇴한 회원"으로 남음, 자기소개·프로필 이미지·좋아요(글·댓글)·스크랩·받은 알림·알림 설정·소셜 계정 연결·차단(내가 한 것과 나를 대상으로 한 것)·임시 글은 지워짐, 내 쪽지함은 비워지고 상대에게는 "탈퇴한 회원"의 쪽지로 남음(55), 관리자는 403, 현재 비밀번호를 3번 연속 틀리면 로그인처럼 5분간 429) |
| 내 글 목록 🔒 | GET | /api/members/me/posts?page=0&size=10 | 200 + 페이지 (신고로 숨긴 글도 `hidden: true`로 나옴) |
| 내 댓글 목록 🔒 | GET | /api/members/me/comments?page=0&size=10 | 200 + 페이지 (게시글 제목 포함, 답글이면 `parentId` 포함, 삭제 표시된 댓글 제외, 신고로 숨긴 댓글은 `hidden: true`, 신고로 숨긴 남의 글이면 제목을 가림) |
| 내 스크랩 목록 🔒 | GET | /api/members/me/bookmarks?page=0&size=10 | 200 + 페이지 (글 요약 + `bookmarkedAt`·`liked`, 스크랩한 최신순, 신고로 숨긴 글 제외) |
| 붙지 않은 내 파일 목록 🔒 | GET | /api/members/me/attachments?page=0&size=10 | 200 + 페이지 (`{id, originalName, contentType, size, url, createdAt}`, 글에서 떼어진 파일 포함, 최신순, 52) |
| 내 알림 목록 🔒 | GET | /api/members/me/notifications?page=0&size=10 | 200 + 페이지 (`{id, type, postId, commentId, actor, actorId, createdAt, read, report}`, 최신순, 글에서 부른 멘션이면 `commentId`는 null. 신고 처리 완료 알림은 `postId`·`commentId`·`actor`·`actorId`가 null이고 `report: {target, reason, reportedAt}`를 담음, 다른 알림은 `report`가 null, 45) |
| 회원 차단 🔒 | POST | /api/members/{id}/block | 204 (이미 차단했어도 204, 자기 자신·숫자가 아닌 id는 400, 없는 회원·탈퇴한 회원은 404, 1,000명을 넘으면 409, 상대에게 알리지 않음) |
| 차단 해제 🔒 | DELETE | /api/members/{id}/block | 204 (차단하지 않았어도 204, 숫자가 아닌 id는 400, 없는 회원·탈퇴한 회원은 404) |
| 내 차단 목록 🔒 | GET | /api/members/me/blocks?page=0&size=10 | 200 + 페이지 (`{memberId, nickname, blockedAt}`, 최근 차단 순) |
| 안 읽은 알림 수 🔒 | GET | /api/members/me/notifications/unread-count | 200 `{"count": 3}` |
| 알림 읽음 🔒 | POST | /api/notifications/{id}/read | 204 (없거나 남의 알림은 404) |
| 모두 읽음 🔒 | POST | /api/members/me/notifications/read-all | 204 |
| 내 알림 설정 🔒 | GET | /api/members/me/notification-settings | 200 `{"COMMENT": true, "REPLY": true, "MENTION": true, "REPORT_PROCESSED": true}` (바꾸지 않았으면 모두 true) |
| 알림 설정 바꾸기 🔒 | PATCH | /api/members/me/notification-settings | 200 + 모든 종류의 현재 값 (본문에 바꿀 종류만, 예: `{"MENTION": false}`. 모르는 종류·값이 true·false가 아니면 400, 정지·미인증 회원도 됨) |
| 쪽지 보내기 🔒 | POST | /api/messages | 201 + 쪽지 (본문 `{recipientId, content}`, `recipientId`는 응답의 `authorId`나 회원 검색(58)의 `id`. 입력값 오류·자기 자신은 400, 정지·이메일 미인증은 403, 없는 회원·탈퇴한 회원은 404, 내가 차단한 회원은 409, 1분에 5개를 넘으면 429, 관리자 제외, 55) |
| 받은 쪽지 목록 🔒 | GET | /api/members/me/messages/received?page=0&size=10 | 200 + 페이지 (`{id, partner, partnerId, content, createdAt, read}`, 최신순, `partner`는 보낸 회원, 탈퇴했으면 `partnerId`가 null, 55) |
| 보낸 쪽지 목록 🔒 | GET | /api/members/me/messages/sent?page=0&size=10 | 200 + 페이지 (받은 쪽지와 같은 모양, `partner`는 받는 회원, `read`는 상대가 읽었는지, 55) |
| 안 읽은 쪽지 수 🔒 | GET | /api/members/me/messages/unread-count | 200 `{"count": 3}` |
| 쪽지 읽음 🔒 | POST | /api/messages/{id}/read | 204 (이미 읽었어도 204, 받은 쪽지가 아니거나 지웠으면 404, 55) |
| 쪽지 지우기 🔒 | DELETE | /api/messages/{id} | 204 (내 쪽지함에서만 지움, 내 쪽지가 아니거나 이미 지웠으면 404, 55) |
| 쪽지 신고 🔒 | POST | /api/messages/{messageId}/reports | 204 (본문은 글 신고와 같음. 받은 쪽지가 아니거나 지웠으면 404, 이미 신고했으면 409, 정지·미인증 회원도 됨, 57) |
| 게시글 작성 🔒 | POST | /api/posts | 201 (본문에 `board` 필수, 없거나 모르는 게시판은 400, 관리자 전용 게시판(공지)에 일반 회원은 403, 이메일 미인증은 403, 1분에 3개를 넘으면 429, 관리자 제외. `mentionIds`(회원 id 배열, 선택)로 부른 회원에게 알림, 5명을 넘거나 양수가 아닌 id는 400. `attachmentIds`(먼저 올린 파일 id 배열, 선택)로 이미지를 붙임, 남의 파일·다른 글에 붙은 파일·없는 파일은 400, 5개를 넘으면 400, 42. `poll`(선택)로 투표를 붙임, 항목 수·길이·같은 항목·마감 범위가 틀리면 400, 54. `tags`(문자열 배열, 선택)로 태그를 붙임, 수·길이·글자가 틀리면 400, 59) |
| 게시글 목록·검색 | GET | /api/posts?board=&tag=&keyword=&sort=latest&page=0&size=10 | 200 + 페이지 (본문 제외, `board`가 없으면 관리자 전용 게시판을 뺀 전체, 모르는 게시판은 400, `tag`를 주면 그 태그가 붙은 글만(없는 태그는 빈 페이지, 59), `sort`는 latest·likes·views·comments, 모르는 값은 400, 로그인했으면 차단한 회원의 글 제외(관리자 전용 게시판의 글은 제외하지 않음), 신고로 숨긴 글 제외) |
| 게시글 상세 | GET | /api/posts/{id} | 200 (같은 사람이 1시간 안에 처음 보면 조회수 1 증가, 작성자 본인은 세지 않음. 신고로 숨긴 글은 `hidden: true`이고 작성자 본인·관리자가 아니면 제목·본문을 "신고로 숨겨진 글입니다."로 가림. `attachments: [{id, originalName, contentType, size, url}]` 올린 순, 숨긴 글을 가릴 때는 빈 배열, 42. 로그인했으면 내가 좋아요·스크랩했는지 `liked`·`bookmarked`, 아니면 `false`, 44. 투표가 있으면 `poll`에 결과, 없거나 숨긴 글을 가릴 때는 null, 54. `tags`는 붙인 순, 숨긴 글을 가릴 때는 빈 배열, 59) |
| 고정 공지 | GET | /api/posts/notices?size=3 | 200 + 글 요약 배열 (관리자가 고정한 글, 고정한 시각 최신순, `size` 1–10, 신고로 숨긴 글 제외, 로그인했으면 내가 좋아요·스크랩했는지 `liked`(46)·`bookmarked`(50)) |
| 인기 글 | GET | /api/posts/popular?board=&period=week&size=10 | 200 + 글 요약 배열 (`period`(day·week·month) 안에 작성된 글을 좋아요순, 같으면 최신 글 먼저, `size` 1–50, 좋아요 없는 글·숨긴 글·차단한 회원의 글 제외, `board`가 없으면 공지 게시판을 뺀 전체이고 있으면 그 게시판만(공지 게시판은 차단과 무관, 47), 모르는 `period`는 400, 없는 게시판은 400(둘 다면 `period`가 먼저)) |
| 임시 저장 🔒 | POST | /api/drafts | 201 + 임시 글 `{id, board, title, content, createdAt, updatedAt}` (제목·본문 모두 비면 400, 20개를 넘으면 409) |
| 내 임시 글 목록 🔒 | GET | /api/drafts?page=0&size=10 | 200 + 페이지 (본문 제외, 최근 저장순) |
| 임시 글 보기·수정·삭제 🔒 | GET·PUT·DELETE | /api/drafts/{id} | 200·200·204 (수정은 저장과 같은 검증으로 400, 없거나 남의 임시 글은 404) |
| 임시 글 게시 🔒 | POST | /api/drafts/{id}/publish | 201 + 글 (글 작성과 같은 확인: 입력값·없는 게시판 400, 정지·미인증·공지 403, 속도 제한 429. 성공하면 임시 글을 지우고, 실패하면 남김) |
| 회원 글 목록 | GET | /api/members/{id}/posts?page=0&size=10 | 200 `{nickname, posts: 페이지}` (`id`는 응답의 `authorId`, 그 회원의 글을 게시판과 무관하게 공지까지 최신순, 없는 회원은 404, 탈퇴한 회원은 404 `탈퇴한 회원입니다.`, 로그인했으면 차단한 회원의 글은 공지만 남음, 신고로 숨긴 글 제외) |
| 게시글 수정 🔒 | PUT | /api/posts/{id} | 200 (본인 글만, 아니면 403. 본문에 `board`를 주면 그 게시판으로 옮김, 관리자 전용 게시판으로는 관리자만. 제목·본문이 바뀌면 이전 내용을 이력으로 남기고, 그런 수정이 1분에 5번을 넘으면 429, 관리자 제외. `attachmentIds`를 주면 첨부를 그 목록으로 바꾸고(빈 배열이면 모두 뗌) 빼면 그대로, 붙이기 오류는 작성과 같음, 첨부만 바꾸면 이력·속도 제한·`updatedAt`과 무관, 42. 처리되지 않은 신고가 있는 글은 409(첨부나 태그만 바꾸는 수정도), 42. `tags`도 `attachmentIds`처럼 주면 바꾸고(빈 배열이면 모두 뗌) 빼면 그대로, 수·길이·글자가 틀리면 400, 59) |
| 글 수정 이력 🔒 | GET | /api/posts/{id}/revisions?page=0&size=10 | 200 + 페이지 (`{id, title, content, editedAt}`, 최신 수정순, 작성자·관리자만, 아니면 403, 없는 글은 404) |
| 게시글 삭제 🔒 | DELETE | /api/posts/{id} | 204 (본인 글 또는 관리자, 글에 딸린 데이터도 함께 삭제, 무엇이 지워지는지는 [연쇄 삭제](docs/00-overview.md#동시-요청-처리). 처리되지 않은 신고가 있는 글은 작성자도 지울 수 없어 409, 관리자는 지움, 42) |
| 파일 올리기 🔒 | POST | /api/attachments | 201 `{id, originalName, contentType, size, url}` (multipart의 `file`, JPEG·PNG·GIF·WebP만, 형식은 파일 앞부분으로 확인. 빈 파일·없는 파일·다른 형식(SVG 포함)은 400, 5MB를 넘으면 413, 정지·이메일 미인증은 403, 1분에 10개를 넘으면 429(`Retry-After` 포함, 관리자 제외), 24시간 안에 글에 붙이지 않으면 지워짐, 42. 글에 붙지 않은 파일(떼어진 파일 포함)이 이미 20개면 409, 관리자 제외, 43) |
| 파일 받기 | GET | /api/attachments/{id} | 200 + 파일 (올릴 때 확인한 `Content-Type`, `X-Content-Type-Options: nosniff`, `Content-Security-Policy: default-src 'none'; sandbox`, `Content-Disposition: inline`(원래 이름), `Cache-Control: private`. 글에 붙지 않은 파일은 올린 회원만, 신고로 숨긴 글의 파일은 작성자·관리자만, 그 밖과 없는 파일은 404, 42) |
| 붙지 않은 파일 지우기 🔒 | DELETE | /api/attachments/{id} | 204 (내가 올렸고 글에 붙지 않은 파일만, 글에서 떼어진 파일 포함. 글에 붙은 파일은 409, 없는 파일·남의 파일은 관리자에게도 404, 정지 중에도 됨, 52) |
| 투표하기·바꾸기 🔒 | PUT | /api/posts/{id}/poll/vote | 200 + 투표 결과 (본문 `{optionIds}`, 이전에 고른 것을 바꿈. 없는 항목·빈 배열·하나만 고르는 투표에 여러 개는 400, 이메일 미인증은 403, 없는 글·투표 없는 글·신고로 숨긴 남의 글은 404, 마감 뒤는 409, 54) |
| 투표 취소 🔒 | DELETE | /api/posts/{id}/poll/vote | 204 (투표하지 않았어도, 이메일 미인증이어도 204. 없는 글·투표 없는 글·신고로 숨긴 남의 글은 404, 마감 뒤는 409, 54) |
| 좋아요 🔒 | POST | /api/posts/{id}/likes | 204 (이미 눌렀어도 204, 한 번만 셈. 신고로 숨긴 남의 글(관리자 제외)은 404) |
| 좋아요 취소 🔒 | DELETE | /api/posts/{id}/likes | 204 (누르지 않았어도 204) |
| 스크랩 🔒 | POST | /api/posts/{id}/bookmarks | 204 (이미 스크랩했어도 204) |
| 스크랩 취소 🔒 | DELETE | /api/posts/{id}/bookmarks | 204 (스크랩하지 않았어도 204) |
| 게시글 신고 🔒 | POST | /api/posts/{id}/reports | 204 (자기 글은 400, 이미 신고했으면 409, 이메일 미인증은 403. 처리되지 않은 신고가 기준에 이르면 글을 숨김, 아래 33) |
| 댓글 신고 🔒 | POST | /api/comments/{id}/reports | 204 (자기 댓글은 400, 이미 신고했으면 409, 삭제 표시된 댓글은 404, 이메일 미인증은 403. 기준에 이르면 댓글을 숨김) |
| 댓글·답글 작성 🔒 | POST | /api/posts/{postId}/comments | 201 (`parentId`가 있으면 답글, 답글에 단 답글은 최상위 댓글에 붙음, 답글 포함 1분에 10개를 넘으면 429, 이메일 미인증은 403, 관리자 제외. `mentionIds`는 글 작성과 같음) |
| 댓글 목록 | GET | /api/posts/{postId}/comments?sort=oldest&page=0&size=10 | 200 + 페이지 (최상위 댓글을 `sort`(oldest 오래된 순·likes 좋아요순, 좋아요순은 좋아요 수가 같으면 최신 댓글 먼저이고 삭제 표시된 댓글은 맨 뒤, 48) 순으로, 모르는 `sort`는 400, 답글 수와 처음 3개 답글 포함, 신고로 숨긴 댓글·답글은 `hidden: true`이고 작성자 본인·관리자가 아니면 "신고로 숨겨진 댓글입니다."로 가림, 로그인했으면 차단한 회원의 댓글·답글은 "차단한 회원의 댓글입니다."로 가리고 `blocked: true`. 댓글·답글마다 로그인한 내가 좋아요했는지 `liked`, 44) |
| 답글 목록 | GET | /api/comments/{id}/replies?page=0&size=10 | 200 + 페이지 (오래된 순, 신고로 숨긴 답글과 로그인했으면 차단한 회원의 답글은 가림. 답글마다 내가 좋아요했는지 `liked`, 44) |
| 댓글 수정 🔒 | PUT | /api/comments/{id} | 200 (본인 댓글만. 처리되지 않은 신고가 있는 댓글은 409, 42) |
| 댓글 삭제 🔒 | DELETE | /api/comments/{id} | 204 (본인 댓글 또는 관리자, 답글이 있으면 "삭제된 댓글입니다."로 남고 마지막 답글이 지워지면 함께 지워짐. 처리되지 않은 신고가 있는 댓글은 작성자도 지울 수 없어 409, 관리자는 지움, 42) |
| 댓글 좋아요 🔒 | POST | /api/comments/{id}/likes | 204 (답글도 됨, 이미 눌렀어도 204, 한 번만 셈. 삭제 표시된 댓글, 신고로 숨긴 남의 댓글(관리자 제외), 내가 차단한 회원의 댓글은 404) |
| 댓글 좋아요 취소 🔒 | DELETE | /api/comments/{id}/likes | 204 (누르지 않았어도 204, 가려진 댓글도 취소 가능) |
| 신고 목록 (관리자) 🔒 | GET | /api/admin/reports?page=0&size=10 | 200 + 페이지 (처리되지 않은 신고를 글 단위로, 최근 신고 순, 신고로 숨겨졌는지 `hidden`) |
| 신고 기각 (관리자) 🔒 | POST | /api/admin/reports/posts/{postId}/dismiss | 204 (신고로 숨긴 글을 다시 보이게 함. 처리한 신고의 신고자에게 처리 완료 알림, 45) |
| 댓글 신고 목록 (관리자) 🔒 | GET | /api/admin/reports/comments?page=0&size=10 | 200 + 페이지 (처리되지 않은 신고를 댓글 단위로, 최근 신고 순, 신고로 숨겨졌는지 `hidden`) |
| 댓글 신고 기각 (관리자) 🔒 | POST | /api/admin/reports/comments/{commentId}/dismiss | 204 (신고로 숨긴 댓글을 다시 보이게 함, 없거나 삭제 표시된 댓글은 404. 처리한 신고의 신고자에게 처리 완료 알림, 45) |
| 신고 승인 (관리자) 🔒 | POST | /api/admin/reports/posts/{postId}/resolve | 200 `{resolvedCount, suspension, suspendedUntil}` (글을 지움, 본문 `{"suspendDays": 7, "reason": "..."}`를 보내면 작성자도 정지, 둘 다 빼면(`{}`) 삭제만. 한쪽만 보내면 400, 처리되지 않은 신고가 없으면 409, 관리자 작성자를 정지하려 하면 403, 탈퇴한 작성자는 정지를 건너뜀, 이미 같거나 더 긴 정지(영구 포함) 중이면 그대로 둠. `suspension`은 `NONE`(정지 안 보냄)·`APPLIED`(정지함, `suspendedUntil`은 새 끝 시각)·`KEPT`(그대로 둠, 기존 끝 시각, 영구면 null)·`SKIPPED_WITHDRAWN`(탈퇴해 건너뜀), 41. 승인한 신고의 신고자에게 처리 완료 알림, 45) |
| 댓글 신고 승인 (관리자) 🔒 | POST | /api/admin/reports/comments/{commentId}/resolve | 200 (글 신고 승인과 같은 응답. 답글이 있으면 삭제 표시, 삭제 표시된 댓글은 404. 신고자에게 처리 완료 알림, 45) |
| 쪽지 신고 목록 (관리자) 🔒 | GET | /api/admin/reports/messages?page=0&size=10 | 200 + 페이지 (`{messageId, sender, senderId, content, sentAt, reason, detail, reportedAt}`, 처리되지 않은 신고만, 최근 신고 순, 신고한 회원과 자기가 보낸 쪽지의 신고는 나오지 않음, 57) |
| 쪽지 신고 기각 (관리자) 🔒 | POST | /api/admin/reports/messages/{messageId}/dismiss | 204 (신고되지 않은 쪽지와 자기가 보낸 쪽지는 404, 이미 처리했으면 409. 신고자에게 처리 완료 알림, 57) |
| 쪽지 신고 승인 (관리자) 🔒 | POST | /api/admin/reports/messages/{messageId}/resolve | 200 (본문·응답은 글 신고 승인과 같음. 쪽지는 지우지 않고 `suspendDays`를 보내면 보낸 회원을 정지. 신고되지 않은 쪽지와 자기가 보낸 쪽지는 404, 이미 처리했으면 409. 신고자에게 처리 완료 알림, 57) |
| 역할 변경 (관리자) 🔒 | PUT | /api/admin/members/role | 204 (본문 `{"email": "...", "role": "ADMIN"}`, 관리자는 강등할 수 없어 403, 정지된 회원은 관리자로 바꿀 수 없어 403) |
| 회원 정지 (관리자) 🔒 | PUT | /api/admin/members/suspension | 204 (본문 `{"email": "...", "days": 7, "reason": "..."}`, `days`를 빼면 영구 정지, 관리자 대상은 403) |
| 정지 해제 (관리자) 🔒 | DELETE | /api/admin/members/suspension?email= | 204 (정지 중이 아니어도 204) |
| 프로필 초기화 (관리자) 🔒 | DELETE | /api/admin/members/{id}/profile | 204 (자기소개와 프로필 이미지를 지움, 닉네임은 그대로, 지울 것이 없어도 204, 없는 회원·탈퇴한 회원은 404, 53) |
| 정지 회원 목록 (관리자) 🔒 | GET | /api/admin/members/suspended?q=&page=0&size=10 | 200 + 페이지 (`{id, email, nickname, suspendedUntil, suspensionReason, suspendedAt, suspendedById}`, 지금 정지 중인 회원만, 끝 시각이 빠른 순·영구 정지는 맨 뒤, `q`는 이메일·닉네임 부분 일치) |
| 게시판 목록 | GET | /api/boards | 200 `[{"code": "NOTICE", "name": "공지", "adminOnly": true}, ...]` (만든 순서) |
| 태그 목록 | GET | /api/tags?q=&size=10 | 200 `[{name, postCount}]` (글이 많은 순, `q`를 주면 그 글자로 시작하는 태그만. 관리자 전용 게시판의 글과 숨긴 글은 세지 않음, 59) |
| 게시판 만들기 (관리자) 🔒 | POST | /api/admin/boards | 201 (본문 `{"code": "EVENT", "name": "이벤트", "adminOnly": false}`, 같은 코드는 409) |
| 게시판 수정 (관리자) 🔒 | PUT | /api/admin/boards/{code} | 200 (본문 `{"name": "...", "adminOnly": true}`, 코드는 못 바꿈) |
| 게시판 삭제 (관리자) 🔒 | DELETE | /api/admin/boards/{code} | 204 (글이 있는 게시판은 409) |
| 글 고정 (관리자) 🔒 | PUT | /api/admin/posts/{id}/pin | 204 (이미 고정됐어도 204, 어느 게시판의 글이든) |
| 고정 해제 (관리자) 🔒 | DELETE | /api/admin/posts/{id}/pin | 204 (고정되지 않았어도 204) |
| 작업 기록 (관리자) 🔒 | GET | /api/admin/audit-logs?adminId=&action=&page=0&size=10 | 200 + 페이지 (`{id, adminId, adminNickname, action, targetType, targetId, detail, createdAt}`, 최신순, `adminId`·`action`으로 거름, 모르는 `action`·숫자가 아닌 `adminId`는 400, 관리자가 아니면 403, 40) |
| 상태 확인 | GET | /actuator/health | 200 `{"status":"UP"}` |

목록은 기본 10개씩 보여줍니다(`page` 0–10,000,000, `size` 1–100). 게시글 목록은 `sort`로 정렬하고(기본 최신순), 댓글 목록은 `sort`로 정렬하고(기본 오래된 순, 48), 답글은 오래된 순, 신고 목록은 최근 신고 순, 정지 회원 목록은 끝 시각이 빠른 순(영구 정지는 맨 뒤), 나머지는 최신순입니다. 고정 공지는 페이지 없이 `size` 1–10(기본 3)이고 고정한 시각 최신순입니다. 인기 글(34)도 페이지 없이 `size` 1–50(기본 10)입니다. 회원 검색(58)도 페이지 없이 `size` 1–20(기본 10)이고, 닉네임이 똑같은 것 → 앞부분이 같은 것 → 나머지 순(같으면 닉네임·id 순)입니다. 태그 목록(59)도 페이지 없이 `size` 1–20(기본 10)이고, 글이 많은 순(같으면 이름순)입니다. 임시 글 목록(35)은 최근 저장순, 글 수정 이력(36)은 최신 수정순입니다.
페이지 응답은 `{content, page, size, totalElements, totalPages}` 형식입니다.
게시글 응답에는 좋아요 수(`likeCount`)·댓글 수(`commentCount`, 답글 포함, 삭제 표시된 댓글 제외)·조회수(`viewCount`)가 들어갑니다. 정렬에서 값이 같으면 최신 글이 먼저입니다. (37 이후) 댓글·답글 응답(목록·답글 목록·작성·수정·내 댓글 목록)에도 좋아요 수(`likeCount`)가 들어가고, 가려진 댓글도 수는 그대로 보입니다. (44 이후) 글 상세·작성·수정 응답에는 로그인한 내가 좋아요·스크랩했는지(`liked`·`bookmarked`), 댓글·답글 목록과 댓글 작성·수정 응답에는 내가 좋아요했는지(`liked`)가 들어갑니다. 로그인하지 않았거나 작성 응답이면 `false`이고, 가려진 글·댓글도 실제 값을 보여 줍니다. 내 댓글 목록에는 넣지 않습니다. (46 이후) 글 목록(목록·검색·인기 글·회원 글·내 글·고정 공지)의 글 요약과 내 스크랩 목록에도 내가 좋아요했는지(`liked`)가 들어갑니다. 로그인하지 않았으면 `false`이고, 내 글 목록의 숨긴 글도 실제 값입니다. 목록의 `bookmarked`는 없습니다. (49 이후) 글 상세·작성·수정·임시 글 게시 응답과 글 목록(목록·검색·인기 글·회원 글·내 글·고정 공지)의 글 요약, 내 스크랩 목록에 제목·본문을 마지막으로 고친 시각(`editedAt`, `updatedAt` 뒤)이 들어갑니다. 수정 이력(36)을 남기는 수정만 치고(같은 값으로 고치거나 게시판만 옮기거나 첨부만 바꾸면 그대로), 고친 적 없으면 `null`이며, 숨긴 글도 그대로 보입니다. `updatedAt`은 지금처럼 게시판 이동에도 바뀝니다. 글의 `editedAt`은 수정 이력(36) 첫 항목의 `editedAt`과 같습니다. (50 이후) 같은 글 목록(내 스크랩 목록 제외)에 내가 스크랩했는지(`bookmarked`, `liked` 바로 뒤)도 들어갑니다. 로그인하지 않았으면 `false`이고, 내 글 목록의 숨긴 글도 실제 값입니다. 좋아요와 스크랩은 페이지의 글 id로 한 쿼리로 함께 읽습니다. (51 이후) 댓글·답글 응답(목록·답글 목록·작성·수정·내 댓글 목록)에도 본문을 마지막으로 고친 시각(`editedAt`, `updatedAt` 뒤)이 들어갑니다. 고친 적 없거나 삭제 표시된 댓글이면 `null`이고, 같은 본문으로 고치거나 좋아요·숨김이 바뀐 것은 치지 않으며, 숨김·차단으로 가려진 댓글도 그대로 보입니다. (59 이후) 글 응답과 모든 글 목록(내 스크랩 목록 포함)에 태그(`tags`, 붙인 순, 없으면 빈 배열)가 들어갑니다.

- **오류 응답**: 모든 오류는 `{ "status": 404, "message": "..." }` 형식으로 돌려줍니다(400·401·403·404·405·409·413·415·429·500).
- **검증 규칙**:
  - 임시 글(35): 게시판 코드 20자 이하, 제목 100자 이하, 본문 5000자 이하, 모두 비어도 되지만 제목이나 본문 중 하나는 있어야 함(공백만 있으면 빈 것으로 봄). 게시할 때 게시글 규칙을 적용
  - 게시글: 제목 1–100자, 본문 1–5000자, `board`는 게시판 코드(작성에 필수, 20자 이하), `mentionIds`는 선택, 최대 5개(중복도 셈), 각 id는 양수, `attachmentIds`는 선택, 각 id는 양수, 중복을 뺀 개수가 5개 이하(42). `tags`는 선택, 최대 5개(중복도 셈), 각각 앞뒤 공백을 뺀 뒤 1–20자이고 글자·숫자·`_`·`-`만(59)
  - 투표(54): 항목 2–10개, 각 1–50자(앞뒤 공백을 빼기 전 길이, 공백만은 안 됨), 공백을 뺀 뒤 같은 항목은 안 됨. `endsAt`은 선택이고 10분 뒤부터 365일 뒤까지. 투표하기의 `optionIds`는 1–10개(중복도 셈)
  - 쪽지(55): `recipientId` 필수, 내용 1–1000자(공백만은 안 됨)
  - 게시판: 코드는 영문 대문자로 시작하고 대문자·숫자·`_` 20자 이하(대소문자 구분), 이름 1–30자
  - 댓글: 1–500자 (`parentId`는 같은 글의 삭제되지 않은 댓글, 답글에 단 답글은 최상위 댓글에 붙음), `mentionIds`는 게시글과 같음
  - 검색어: 50자 이하
  - 글 목록의 `tag`와 태그 목록의 `q`(59): 20자 이하(비면 조건 없음), 태그 목록의 `size` 1–20
  - 회원 검색(58): `q` 1–20자(앞뒤 공백을 빼기 전 길이, 공백만은 안 됨, 대소문자 무시), `size` 1–20
  - 회원: 이메일 255자 이하(대소문자 구분 없음), 비밀번호 8–50자·72바이트 이하, 닉네임 20자 이하, 자기소개(`bio`, 53) 200자 이하
  - 비밀번호 재설정(28): 이메일 형식·255자 이하, 새 비밀번호는 가입과 같음(8–50자·72바이트 이하), `token` 필수
  - 이메일 인증(29): `token` 필수
  - 소셜 가입(56): 닉네임은 가입과 같음(20자 이하). 연결 시작의 `password` 필수
  - 이메일 변경(32): 새 이메일은 가입과 같음(이메일 형식·255자 이하, 대소문자 구분 없음), `password` 필수, 확인의 `token` 필수
  - 신고: 사유 `SPAM`·`ABUSE`·`ILLEGAL`·`ETC` 중 하나, 설명(`detail`) 200자 이하, `ETC`면 설명 필수
  - 역할 변경: 이메일 255자 이하, `role`은 `USER`·`ADMIN` 중 하나
  - 회원 정지: 이메일 255자 이하, `days` 1–365(빼면 영구 정지), 사유 1–200자 (해제의 `email` 파라미터도 이메일 형식·255자 이하)
  - 정지 회원 찾기(26): `q` 100자 이하(앞뒤 공백 제거, 비면 전체, 대소문자 무시)
  - 신고 승인(41): `suspendDays` 1–365, 사유 200자 이하. 정지하려면 둘 다, 삭제만 하려면 둘 다 뺌. 쪽지 신고(57)는 둘 다 빼면 처리됨으로만 바꿈
- **관리자**: 남의 글·댓글을 지우고(고칠 수는 없음) 신고를 처리합니다. 권한은 요청마다 DB의 현재 역할로 확인하므로, 역할을 바꾸면 로그인한 상태에서도 다음 요청부터 적용됩니다.
  - 첫 관리자는 DB에서 직접 만듭니다: `update member set role = 'ADMIN' where email = '...';` 그 뒤로는 역할 변경 API로 관리자를 추가합니다. 관리자끼리는 강등할 수 없으므로, 관리자를 해제할 때도 DB에서 `role = 'USER'`로 바꿉니다. 관리자는 탈퇴할 수 없으므로 먼저 해제합니다.
  - (29 이후) 관리자는 이메일 인증을 확인하지 않으므로 미인증 관리자가 있을 수 있습니다(DB에서 만들었거나, 인증 전에 역할 변경 API로 올린 경우). DB에서 관리자를 해제할 때는 인증 시각도 함께 채웁니다: `update member set role = 'USER', email_verified_at = coalesce(email_verified_at, current_timestamp) where email = '...';` 그러지 않으면 해제 뒤 글·댓글 작성과 글·댓글 신고가 403입니다.
  - 관리자는 회원을 정지할 수 있습니다(21). 정지된 회원은 글·댓글·답글 작성, 글·댓글 수정, 글·댓글 신고, 닉네임·자기소개 수정, 프로필 이미지 올리기(53), 이메일 변경(32), 쪽지 보내기(55)가 403(`정지된 회원입니다. (끝 시각 까지)`)이고, 로그인(소셜 포함)·소셜 계정 연결·해제(56)·읽기·알림 읽음·알림 설정·좋아요·스크랩·투표(54)·쪽지 읽기·지우기(55)·쪽지 신고(57)·자기 글·댓글 삭제·붙지 않은 파일 지우기(52)·프로필 이미지 지우기(53)·탈퇴는 됩니다. 요청마다 DB를 보므로 이미 로그인한 세션·토큰에도 바로 적용됩니다. 관리자는 정지할 수 없습니다. 정지 중에 탈퇴하면 정지가 끝날 때까지 같은 이메일로 다시 가입하거나 그 이메일로 바꿀 수 없습니다(403). 지금 정지 중인 회원은 관리자가 목록으로 볼 수 있습니다(26, 정지한 시각·관리자 id 포함).
  - 관리자의 삭제·신고 기각·승인(41)·역할 변경·정지·해제·글 고정·해제·숨김 해제와 신고 자동 숨김은 `board.security` 로그에 남습니다(남기는 이벤트 전체는 [12의 보안 이벤트 목록](docs/12-production-security.md#보안-이벤트-목록)).
  - (41 이후) 신고를 승인하면 글·댓글 삭제(관리자 삭제와 같음)와 작성자 정지(21과 같음, 영구 정지는 21의 API로)를 한 트랜잭션으로 합니다. 신고 행은 글과 함께 지워지므로 몇 개를 승인했는지는 작업 기록·보안 로그의 `count`로 남습니다. 답글이 있어 삭제 표시만 되는 댓글의 신고는 지워지지 않고 처리됨(`dismissedAt`)으로 남아, DB에서는 기각과 구별되지 않습니다. 신고한 회원에게는 처리 완료만 알리고(45) 작성자에게는 알리지 않습니다. (57 이후) 쪽지 신고를 승인하면 쪽지는 지우지 않고, 신고 행은 처리됨으로 남습니다.
  - (40 이후) 관리자 작업은 DB에도 남고 `GET /api/admin/audit-logs`로 조회합니다(남기는 작업 전체는 [40의 남기는 작업](docs/40-admin-audit-log.md#남기는-작업)). 바뀌지 않은 요청·실패한 작업·관리자가 자기 글·댓글을 지운 것(신고 승인은 제외, 41)은 남지 않고, 대상을 지워도 기록은 남습니다. 1년이 지난 기록은 매일 새벽 예약 작업이 지웁니다(`board.admin-audit-log.retention`·`cleanup-cron`).
- **작성 속도 제한(20)**: 회원마다 최근 1분 동안 글은 3개, 댓글·답글은 10개까지 쓸 수 있습니다(`board.write-limit.post`·`comment`·`window`). 넘으면 429와 `Retry-After`(다시 쓸 수 있을 때까지 남은 초)를 돌려줍니다.
  - 성공한 작성만 세고(400·404로 끝난 요청은 세지 않음), 글을 지워도 한도는 돌아오지 않습니다. 수정·삭제·좋아요·신고는 제한하지 않고, 관리자도 제한하지 않습니다.
  - (36 이후) 글 수정도 회원마다 최근 1분에 5번까지입니다(`board.write-limit.post-edit`, 작성과 따로 셈). 제목·본문이 바뀌어 이력을 남긴 수정만 세고, 같은 값으로 고치거나 게시판만 옮기면 세지 않습니다. 댓글 수정·삭제·좋아요·신고는 그대로 제한하지 않습니다.
  - (42 이후) 파일 올리기도 회원마다 최근 1분에 10개까지입니다(`board.write-limit.attachment`, 글·댓글과 따로 셈). 성공한 올리기만 셉니다. (53 이후) 프로필 이미지 올리기도 이 한도에 합쳐서 셉니다.
  - (55 이후) 쪽지 보내기도 회원마다 최근 1분에 5개까지입니다(`board.write-limit.message`, 글·댓글과 따로 셈). 성공한 보내기만 셉니다.
  - 기록은 메모리에 있어 재시작하면 초기화되고 서버가 여러 대면 공유되지 않습니다(로그인 실패 횟수와 같음).
- **고정 공지(24)**: 관리자가 어느 게시판의 글이든 고정할 수 있고, `GET /api/posts/notices`가 고정한 시각 최신순으로 돌려줍니다. 개수 제한은 없고 조회 `size`만큼 보입니다. 다시 고정해도 고정 시각은 그대로이며(맨 위로 올리려면 해제 후 다시 고정), 고정·해제는 글의 수정 시각을 바꾸지 않고 보안 로그에 남습니다.
- **게시판(23)**: 글은 게시판에 속합니다. 처음 게시판은 `NOTICE`(공지, 관리자 전용)·`FREE`(자유)·`QNA`(질문)이고, 기존 글은 `FREE`로 옮겨졌습니다. 관리자가 게시판을 만들고 고치며, 글이 없는 게시판만 지울 수 있습니다. 관리자 전용 게시판은 관리자만 글을 쓰거나 옮길 수 있고, `board` 없이 조회한 전체 목록(검색 포함)에서 빠집니다.
  - **바뀐 점:** 글 작성 본문에 `board`가 필수입니다(없으면 400). 글 응답(상세·목록·내 글·내 스크랩)에 `board: {code, name, adminOnly}`가 들어갑니다.
- **작성자 id(27)**: 글 응답(작성·수정·상세·목록·내 글·내 스크랩·고정 공지·회원 글 목록·인기 글(34)·임시 글 게시(35))과 댓글 응답(댓글·답글 목록, 작성·수정)에 `authorId`, 알림에 `actorId`가 들어갑니다. 회원 글 목록을 부를 때 씁니다. 삭제 표시된 댓글과 탈퇴한 회원은 null입니다. (30 이후) 차단해 가린 댓글·답글도 null입니다. (33 이후) 신고로 숨겨 가린 댓글·답글도 null입니다.
- **알림(22)**: 내 글에 댓글이 달리면 `COMMENT`, 내 댓글·답글에 답글이 달리면 `REPLY` 알림이 생깁니다(답글에 단 답글은 최상위 댓글에 붙지만 알림은 답한 답글의 작성자가 받음). 내가 한 행동, 탈퇴한 회원에게는 만들지 않습니다. (30 이후) 받을 회원이 댓글 작성자를 차단했어도 만들지 않습니다. 클라이언트가 안 읽은 수를 주기적으로 조회하는 방식(폴링)이고, 좋아요는 알리지 않습니다. 글·댓글을 지우면(답글이 있어 삭제 표시만 되는 댓글 포함) 그 알림도 지워집니다. 읽은 지 30일이 지난 알림은 매일 새벽 예약 작업이 지우고(25, `board.notification.read-retention`·`cleanup-cron`), 안 읽은 알림은 지우지 않습니다. (38 이후) 글·댓글 작성 때 `mentionIds`로 부른 회원은 `MENTION` 알림을 받습니다(최대 5명, 없거나 탈퇴한 회원은 건너뜀, 자기 자신·쓴 사람을 차단한 회원·같은 댓글로 `COMMENT`·`REPLY`를 받는 회원은 빠짐, 수정·임시 글 게시는 알리지 않음, 38). (39 이후) 회원은 알림 종류별로 끌 수 있고(`/api/members/me/notification-settings`), 끈 종류는 새로 만들지 않습니다. 이미 받은 알림은 남고, 다시 켜도 끈 동안의 알림은 생기지 않습니다. 댓글·답글 알림을 끈 회원을 그 댓글에서 멘션해도 멘션으로 대신 받지 않습니다(39). (45 이후) 관리자가 신고를 승인하거나 기각하면, 처리된 신고를 한 회원마다 `REPORT_PROCESSED` 알림이 생깁니다. 결과(승인·기각)와 글·댓글·처리한 관리자는 알리지 않아 `postId`·`commentId`·`actor`·`actorId`가 null이고, 내 신고 정보 `report: {target(POST·COMMENT, (57 이후) MESSAGE), reason, reportedAt}`만 담습니다(다른 알림은 `report`가 null). 이미 기각된 신고를 한 회원, 탈퇴한 회원, 이 종류를 끈 회원은 받지 않고, 처리할 신고가 없는 기각은 알림을 만들지 않습니다. 신고된 글·댓글의 작성자와 관리자의 일반 삭제(13)는 알리지 않습니다(45).
- **비밀번호 재설정(28)**: 가입한 이메일로 일회용 링크(`{board.frontend.base-url}/password-reset?token=...`)를 보냅니다. 링크는 30분 동안 한 번만 쓸 수 있고, 다시 요청하면 이전 링크는 무효입니다. 바꾸면 비밀번호 변경처럼 이전 세션·토큰이 모두 끊기고 로그인 실패 횟수도 초기화되며, 새 비밀번호로 다시 로그인합니다(자동 로그인 없음). 정지된 회원도 재설정할 수 있습니다. (29 이후) 이메일을 인증하지 않은 회원은 재설정하면 인증도 됩니다. (56 이후) 소셜 계정 연결도 모두 끊깁니다.
  - 가입 여부를 드러내지 않도록 없는 이메일·탈퇴한 회원도 204이고 메일만 보내지 않습니다. 메일은 요청이 커밋된 뒤 별도 스레드에서 보냅니다(실패하면 로그만).
  - 로컬에서 SMTP 설정(`spring.mail.host`)이 없으면 메일 대신 링크를 로그로 남깁니다. 프런트엔드 주소 기본값은 `http://localhost:3000`입니다.
  - 수명·요청 간격·시간당 한도는 `board.password-reset.token-ttl`·`request-interval`·`hourly-limit`로 바꿉니다. 요청 제한 기록은 메모리에 있어 재시작하면 초기화되고(로그인 실패 횟수와 같음), 실패(500)한 요청은 세지 않습니다. 동시에 기록하는 이메일 수에는 대략의 상한(`board.password-reset.max-tracked-emails`, 기본 10만)이 있어, 가득 차면 처음 보는 이메일은 429입니다. 만료·사용된 토큰은 매일 새벽 5시에 지웁니다(`board.member-token.cleanup-cron`).
- **이메일 인증(29)**: 가입하면 인증 링크(`{board.frontend.base-url}/email-verification?token=...`)를 메일로 보냅니다. 링크는 24시간 동안 한 번만 쓸 수 있고, 다시 받으면 이전 링크는 무효입니다. 확인은 로그인 없이 부릅니다(다른 기기에서 열 수 있음).
  - 인증하지 않은 회원은 글·댓글·답글 작성과 글·댓글 신고, 투표하기(54), 쪽지 보내기(55)가 403(`이메일 인증이 필요합니다.`)이고, 로그인·읽기·좋아요·스크랩·닉네임·자기소개 수정·이메일 변경(32)·알림 설정(39)·쪽지 신고(57)·소셜 계정 연결·해제(56)·탈퇴는 됩니다. 정지된 회원에게는 정지 403이 먼저 보입니다. 요청마다 DB를 보므로 인증하면 다시 로그인하지 않아도 바로 씁니다. 관리자는 확인하지 않습니다.
  - 이 기능 전에 가입한 회원은 마이그레이션(V18)에서 인증된 것으로 채워졌습니다. (56 이후) 구글이 인증한 이메일로 소셜 가입하면 메일 없이 인증된 상태입니다.
  - 다시 받기는 회원마다 1분에 1번, 1시간에 5번까지이고 가입 때 보낸 메일도 셉니다(`board.email-verification.request-interval`·`hourly-limit`, 메모리). 수명은 `board.email-verification.token-ttl`입니다. 만료·사용된 토큰은 비밀번호 재설정 토큰과 함께 매일 지웁니다.
- **이메일 변경(32)**: 현재 비밀번호와 함께 요청하면 새 이메일로 확인 링크(`{board.frontend.base-url}/email-change?token=...`)를 보냅니다. 링크는 24시간 동안 한 번만 쓸 수 있고, 다시 요청하면 이전 링크는 무효입니다. 확인은 로그인 없이 부릅니다.
  - 확인하면 이메일이 바뀌고 인증된 상태가 됩니다(미인증 회원도 가입 때 틀린 이메일을 고칠 수 있음). 세션 이름·JWT의 `sub`가 이메일이라 이전 세션·액세스 토큰은 회원을 찾지 못하고, 리프레시 토큰도 모두 폐기되므로 모든 기기에서 로그인이 끊깁니다. 새 이메일로 다시 로그인합니다. 이전 이메일이 인증된 적 있으면 그 주소로 "이메일이 바뀌었습니다" 알림을 보냅니다(새 주소는 적지 않음, 되돌리기는 운영자에게 문의). 이전 이메일로 보낸 비밀번호 재설정 링크가 남아 있으면 무효가 됩니다. 반대로 비밀번호를 바꾸거나 재설정하면 요청해 둔 이메일 변경 링크가 무효가 됩니다.
  - 정지된 회원은 요청·확인 모두 403입니다(정지 중 이메일을 바꿔 탈퇴·재가입 제한을 피하지 못하게). 요청과 확인 사이에 다른 회원이 그 이메일로 가입했으면 확인은 409이고 링크는 쓰이지 않은 채 남습니다.
  - 요청은 회원마다 1분에 1번, 1시간에 5번까지이고 인증 메일 다시 받기와 따로 셉니다(`board.email-change.request-interval`·`hourly-limit`, 메모리). 수명은 `board.email-change.token-ttl`입니다. 로그인 실패 횟수(09)와 조회수 중복 방지 기록(31)은 이메일로 세므로, 바꾼 뒤 새 이메일은 새로 셉니다.
- **회원 차단(30)**: 회원 각자가 다른 회원을 차단합니다(관리자도, 관리자를 대상으로도 가능, 정지·미인증 회원도 가능). 한쪽 방향이고 상대에게 알리지 않으며, 최대 1,000명입니다.
  - 로그인한 내 요청에서만 적용됩니다: 글 목록·검색·회원 글 목록에서 차단한 회원의 글이 빠지고, 댓글·답글은 자리를 남긴 채 "차단한 회원의 댓글입니다."로 가려지며(`blocked: true`, 수는 그대로), 그 회원의 댓글·답글로 나에게 알림이 생기지 않습니다(이미 받은 알림은 그대로). 로그인하지 않으면 지금과 같습니다. (38 이후) 그 회원이 글·댓글에서 나를 멘션해도 알림이 생기지 않습니다.
  - (34 이후) 인기 글에서도 차단한 회원의 글이 빠집니다(47 이후 `board=NOTICE`를 고르면 차단과 무관).
  - (55 이후) 내가 차단한 회원에게는 쪽지를 보낼 수 없고(409), 나를 차단한 회원에게 보낸 쪽지는 상대에게 나오지 않습니다. 차단하기 전에 받은 쪽지는 그대로 둡니다.
  - (58 이후) 회원 검색에서도 내가 차단한 회원이 빠집니다. 나를 차단한 회원은 그대로 나옵니다.
  - 글 상세, 관리자 전용 게시판(공지)의 글, 고정 공지는 차단과 무관하게 보입니다. 차단당한 회원도 내 글에 댓글을 달 수 있습니다.
  - 공개 목록 API는 로그인 정보가 있으면 읽습니다. JWT 모드에서는 공개 조회(GET)에 붙은 올바른 토큰을 쓰고, 잘못되거나 만료된 토큰은 지금처럼 무시합니다(401이 아님).
  - 탈퇴하면 내가 한 차단과 나를 대상으로 한 차단이 모두 지워집니다.
- **조회수 중복 방지(31)**: 같은 사람이 같은 글을 1시간 안에 다시 보면 조회수를 올리지 않습니다(`board.view-count.dedupe-window`). 로그인했으면 회원(세션·JWT 모두), 아니면 IP(운영은 프록시가 넘긴 실제 IP)로 가리고, 회원은 IP를 보지 않습니다. 작성자 본인의 조회는 세지 않습니다. 올리지 않아도 상세는 200이고 `viewCount`는 현재 값입니다.
  - 기록은 메모리에 있어 재시작하면 초기화되고 서버가 여러 대면 공유되지 않습니다. 같은 공유기 뒤의 비로그인 사용자는 한 사람으로 셉니다. 기록 수에는 대략의 상한(`board.view-count.max-tracked-views`, 기본 10만)이 있고, 가득 차면 처음 보는 조합은 중복 확인 없이 셉니다(조회를 막지 않음).
- **신고 자동 숨김(33)**: 처리되지 않은(기각되지 않은) 신고가 5개에 이르면 관리자가 확인하기 전까지 글·댓글을 숨깁니다(`board.report.auto-hide-threshold`). 가입한 지 7일이 지난 회원의 신고만 셉니다(`board.report.auto-hide-min-member-age`, 셀 때 기준). 관리자의 글·댓글은 숨기지 않습니다(신고는 쌓임). 작성자에게 알리지 않습니다.
  - 숨긴 글은 글 목록·검색·회원 글 목록·고정 공지·스크랩 목록·인기 글(34)에서 누구에게나 빠지고, 내 글 목록에만 `hidden: true`로 나옵니다. 상세는 200이고 작성자 본인·관리자에게는 그대로, 다른 사람에게는 제목·본문이 가려져 보입니다. 숨긴 댓글·답글은 자리를 남기고 가립니다(삭제 표시 → 숨김 → 차단 순). 좋아요·댓글·조회수는 그대로입니다.
  - 관리자가 신고를 기각하면 숨김이 풀리고, 기각된 신고는 다시 세지 않습니다. (42 이후) 처리되지 않은 신고가 있는 동안(숨기기 전 포함)에는 작성자가 고치거나 지울 수 없어(409), 관리자는 신고된 그대로의 내용을 봅니다. 기각하면 다시 고칠 수 있습니다.
- **인기 글(34)**: `GET /api/posts/popular`가 최근 하루·일주일·30일(`period`, 기본 `week`) 안에 작성된 글을 좋아요 수 순으로 돌려줍니다. 기간은 작성 시각 기준이라 오래된 글은 좋아요를 새로 받아도 들지 않고, 좋아요가 없는 글은 빠져 목록이 `size`보다 짧을 수 있습니다. 전체 목록처럼 공지 게시판의 글은 빠집니다. 로그인 없이 부를 수 있습니다. (47 이후) `board`로 한 게시판의 인기 글만 볼 수 있고, 글 목록(23)처럼 공지 게시판도 고를 수 있습니다.
- **임시 저장(35)**: 글을 공개하지 않고 회원당 20개까지 저장해 둡니다. 게시판은 비어도 되고 제목이나 본문 중 하나만 있으면 되며, 게시판이 있는지는 게시할 때 봅니다. 정지·미인증 회원도 저장할 수 있고 게시할 때 403입니다. 본인만 볼 수 있고(관리자도 남의 것은 404), 글 목록·검색·인기 글 등 어디에도 나오지 않습니다. 게시하면 그 시각에 새 글이 생기고, 글 작성 속도 제한도 함께 셉니다. 탈퇴하면 지워집니다.
- **글 수정 이력(36)**: 글의 제목이나 본문을 고치면 바뀌기 전 제목·본문이 이력으로 남습니다(같은 값으로 고치거나 게시판만 옮기면 남지 않음, 게시판은 남기지 않음). 작성자 본인과 관리자만 볼 수 있어, 신고된 글을 작성자가 고쳐도 관리자가 원래 내용을 확인할 수 있습니다. 숨긴 글(33)도 같습니다. 모두 보관하고, 대신 글 수정에 속도 제한을 둡니다(20). 작성자가 탈퇴해도 남고, 글을 지우면 함께 지워집니다. (49 이후) 이력은 작성자·관리자만 보지만, 글 응답에는 제목·본문을 마지막으로 고친 시각 `editedAt`이 공개로 들어갑니다.
- **회원 프로필(53)**: 닉네임·자기소개·이미지·가입일·글 수·댓글 수를 로그인 없이 봅니다. 이메일·정지 여부·역할은 나오지 않습니다. 글 수는 비로그인 회원 글 목록의 전체 수와 같고, 댓글 수는 답글을 포함하며 삭제 표시·숨긴 댓글과 숨긴 글의 댓글을 뺍니다. 로그인했으면 내가 차단했는지를 `blocked`로 알립니다.
  - `authorId`가 있는 글·댓글 응답에 `authorImageUrl`이 함께 나옵니다. 이미지가 없거나 `authorId`가 null이면 null입니다.
  - 이미지는 2MB까지(`board.profile-image.max-file-size`)이고 첨부와 같은 폴더에 둡니다. 바꾸거나 지우거나 탈퇴하면 이전 파일을 지웁니다. 바꾸면 URL의 `v`도 바뀌므로 응답의 URL을 그대로 씁니다.
- **투표(54)**: 글을 쓸 때 `poll: {options, multiple, endsAt}`로 투표를 하나 붙입니다. 항목은 2–10개(각 50자까지, 같은 항목은 400), `multiple`을 빼면 하나만 고르고, `endsAt`을 빼면 마감이 없습니다(있으면 10분 뒤부터 1년 뒤까지). 올린 뒤에는 고칠 수 없고, 임시 글에는 담을 수 없습니다.
  - 글 작성·상세·수정 응답의 `poll`에 결과가 나옵니다: `{multiple, endsAt, closed, voterCount, options: [{id, text, voteCount}], myOptionIds}`. 투표가 없으면 null입니다. 결과는 로그인하지 않아도 보이고, 누가 무엇을 골랐는지는 아무에게도 알리지 않습니다. 신고로 숨긴 글(33)이면 작성자·관리자 말고는 null입니다.
  - 이메일을 인증한 회원만 투표하고(정지 중에도 됨), 마감 전에는 바꾸거나 취소할 수 있습니다. 탈퇴해도 표는 남습니다.
- **태그(59)**: 글을 쓰거나 고칠 때 `tags: ["spring", "jpa"]`로 5개까지 붙입니다. `#` 없이 보내고, 모두 소문자로 저장되며 같은 태그는 하나만 남습니다. `GET /api/posts?tag=spring`은 그 태그가 붙은 글만 보여 주고, `keyword`는 태그를 찾지 않습니다. 태그만 바꾼 수정은 수정 이력(36)·`editedAt`(49)·글 수정 속도 제한(20)과 무관합니다. 임시 글에는 담을 수 없고, 게시한 뒤 수정해서 붙입니다. 입력 자동완성에는 `GET /api/tags?q=`를 씁니다.
- **쪽지(55)**: 회원끼리 1:1로 주고받고, 보낸 회원과 받은 회원만 봅니다(관리자에게도 404, 신고된 쪽지는 57). 받은 쪽지함과 보낸 쪽지함이 따로 있고, 보낸 뒤에는 고치거나 취소할 수 없습니다. 쪽지가 와도 알림(22)은 만들지 않으므로 안 읽은 쪽지 수를 따로 조회합니다.
  - 지우기는 내 쪽지함에서만 지우고 상대에게는 남습니다. 양쪽이 모두 지우면 DB에서도 지워집니다. 오래된 쪽지를 자동으로 지우지는 않습니다.
  - 나를 차단한 회원에게 보내도 201이고 내 보낸 쪽지함에 안 읽음으로 남습니다. 상대에게는 차단을 풀어도 나오지 않습니다(차단 사실을 알리지 않음).
  - (57 이후) 받은 쪽지를 신고할 수 있습니다. 쪽지마다 한 번이고, 정지·미인증 회원도 됩니다. 신고할 때 내용을 복사해 두므로 양쪽이 지워도 관리자가 처리할 수 있고, 관리자는 신고된 쪽지만 봅니다. 보낸 회원에게는 신고 사실을 알리지 않습니다.
  - 복사한 내용과 신고 설명은 처리된 지 90일이 지나면 매일 새벽 예약 작업이 비웁니다(`board.message-report.content-retention`·`cleanup-cron`).
- **소셜 로그인(56)**: 구글·카카오 계정으로 가입하고 로그인합니다. 세션·JWT 모드에서 모두 되고, 클라이언트 id를 설정한 제공자만 켜집니다. 회원은 이메일이 아니라 제공자의 식별자로 찾으므로 어느 쪽 이메일이 바뀌어도 같은 회원입니다.
  - 처음이면 닉네임을 받아야 가입이 끝납니다. 구글이 인증한 이메일이면 인증된 회원이 되고, 카카오는 미인증이라 인증 메일을 받습니다. 제공자가 이메일을 주지 않으면 가입할 수 없습니다.
  - 이미 가입된 이메일이면 자동으로 연결하지 않습니다. 비밀번호로 로그인한 뒤 직접 연결합니다. 비밀번호를 재설정하면 연결이 모두 끊깁니다.
  - 소셜로 가입한 회원은 비밀번호가 없습니다(`passwordSet: false`). 비밀번호·이메일 변경, 탈퇴, 연결 해제는 재설정 메일(28)로 비밀번호를 정한 뒤에 합니다.
  - JWT 모드는 토큰을 주소에 싣지 않습니다. `result=login`으로 돌아오면 `/api/auth/refresh`로 액세스 토큰을 받습니다. 다른 출처의 프론트엔드는 가입 마치기와 연결 시작에도 `credentials: 'include'`를 붙입니다.
  - 닉네임을 기다리는 시간과 연결 주소의 수명은 `board.social-login.sign-up-ttl`(10분)·`link-ttl`(5분)로 바꿉니다.
- **이미지 첨부(42)**: 이미지를 `POST /api/attachments`로 먼저 올리고, 받은 id를 글 작성·수정의 `attachmentIds`로 붙입니다. 글 하나에 5개, 파일 하나에 5MB까지이고(`board.attachment.max-per-post`·`max-file-size`), 형식은 확장자나 요청의 `Content-Type`이 아니라 파일 앞부분으로 확인합니다(JPEG·PNG·GIF·WebP, SVG는 받지 않음).
  - 파일은 DB가 아닌 디스크(`board.attachment.dir`)에 서버가 만든 이름(UUID)으로 저장하고, 원래 이름(255자로 자름)은 DB에만 둡니다. 원래 이름은 올리기 응답·글 상세의 `originalName`과 받을 때의 `Content-Disposition`으로 돌려주고, 저장 경로에는 쓰지 않습니다.
  - 자기가 올렸고 다른 글에 붙지 않은 파일만 붙일 수 있습니다. 같은 파일을 두 글에 동시에 붙여도 한쪽만 성공합니다. 임시 글(35)에는 붙일 수 없습니다.
  - 받기는 로그인 없이 부를 수 있고, 글 상세처럼 차단(30)과 무관합니다. 붙지 않은 파일은 올린 회원만, 신고로 숨긴 글(33)의 파일은 작성자·관리자만 받고 그 밖에는 404입니다.
  - 글을 지우거나 수정에서 빼면 파일은 글에서 떼어집니다. 글에 붙지 않은 채 24시간이 지난 파일은 매시간 예약 작업이 DB와 디스크에서 지웁니다(`board.attachment.orphan-ttl`·`cleanup-cron`). 작성자가 탈퇴해도 붙은 파일은 글과 함께 남습니다.
  - (43 이후) 글에 붙지 않은 파일은 회원마다 20개까지 둘 수 있습니다(`board.attachment.max-unattached`, 글에서 떼어진 파일도 셈, 관리자 제외). 넘으면 409이고, 파일을 글에 붙이거나, 직접 지우거나(52), 정리 작업이 지우면 다시 올릴 수 있습니다.
  - (52 이후) 올린 회원은 글에 붙지 않은 자기 파일을 목록으로 보고 지울 수 있습니다. 글에 붙은 파일은 글에서 먼저 빼야 하고, 남의 파일은 관리자도 지울 수 없습니다. 지워도 올리기 속도 제한(1분에 10개)은 돌려주지 않습니다.
  - 서버가 여러 대가 되면 공유 저장소가 필요합니다(저장소는 인터페이스 뒤에 있어 S3 등으로 바꿀 수 있음). 이미지 크기 조정·썸네일은 하지 않습니다.
- **동시 요청**: 같은 글에 대한 쓰기(글 수정·삭제, 댓글, 좋아요(글·댓글), 스크랩, 신고, 관리자의 신고 기각·승인·글 고정)는 글을 잠가 차례로 처리합니다. 이미 삭제된 대상에 늦게 온 요청은 404입니다. 자세한 내용은 [`docs/00-overview.md`](docs/00-overview.md#동시-요청-처리)에 있습니다.
- **로그인 방식**: 기본은 세션(`JSESSIONID` 쿠키, `SameSite=Lax`)입니다. `board.auth.mode=jwt`로 바꾸면 Bearer 토큰 방식이 됩니다.
  - 이때 `board.jwt.secret`(32바이트 이상, 환경변수 `BOARD_JWT_SECRET`)을 반드시 지정해야 합니다.
  - 액세스 토큰은 15분 동안 유효합니다. 리프레시 토큰(14일)은 `HttpOnly; SameSite=Strict` 쿠키로만 주고받고, `/api/auth/refresh`로 액세스 토큰을 다시 받습니다.

## 설정 (운영)

| 설정 | 환경변수 | 설명 |
| --- | --- | --- |
| `spring.profiles.active=prod` | `SPRING_PROFILES_ACTIVE` | PostgreSQL 사용, 쿠키 `Secure`, 프록시의 `X-Forwarded-*` 신뢰, API 문서(Swagger UI·`/v3/api-docs`) 끔(404) |
| `spring.datasource.*` | `BOARD_DB_URL`, `BOARD_DB_USERNAME`, `BOARD_DB_PASSWORD` | 기본값 없음. 없으면 시작 실패 |
| `board.jwt.secret` | `BOARD_JWT_SECRET` | JWT 모드에서 필수 |
| `board.cors.allowed-origins` | `BOARD_CORS_ALLOWED_ORIGINS` | 프론트엔드 출처(쉼표 구분). 비우면 CORS 꺼짐, `*` 불가 |
| `spring.mail.*`, `board.mail.from` | `BOARD_MAIL_HOST`, `BOARD_MAIL_PORT`(기본 587), `BOARD_MAIL_USERNAME`, `BOARD_MAIL_PASSWORD`, `BOARD_MAIL_FROM` | 비밀번호 재설정(28)·이메일 인증(29)·이메일 변경(32) 메일. SMTP 인증·STARTTLS 필수. 포트 말고는 기본값 없음, 없으면 시작 실패 |
| `board.frontend.base-url` | `BOARD_FRONTEND_BASE_URL` | 메일 링크의 프런트엔드 주소(예: `https://app.example.com`). 기본값 없음, 없으면 시작 실패 |
| `board.attachment.dir` | `BOARD_ATTACHMENT_DIR` | 첨부 파일(42)과 프로필 이미지(53)를 저장할 폴더. 배포와 무관하게 남는 폴더로 지정. 로컬 기본값은 `./data/attachments`이고 `prod`에는 기본값이 없어, 없으면 시작 실패(43) |
| `board.social-login.google.*`, `board.social-login.kakao.*` | `BOARD_SOCIAL_LOGIN_GOOGLE_CLIENT_ID`·`_CLIENT_SECRET`, `BOARD_SOCIAL_LOGIN_KAKAO_CLIENT_ID`·`_CLIENT_SECRET` | 소셜 로그인(56). 선택이고, 클라이언트 id가 없으면 그 제공자는 꺼짐(404). 제공자에 콜백 주소 `https://{API 주소}/api/auth/oauth2/{google 또는 kakao}/callback`을 등록하고, 프록시는 원래 `Host`를 넘겨야 함 |

HTTPS는 앱 앞의 프록시에서 처리합니다. 로그인 실패·차단, 비밀번호 변경, 탈퇴, 관리자 작업 같은 보안 이벤트는 `board.security` 로거로 남습니다(전체 목록은 [12의 보안 이벤트 목록](docs/12-production-security.md#보안-이벤트-목록)).
로컬에서 PostgreSQL로 실행해 보려면 `docker-compose.yml`의 주석을 참고하세요.

## Stack

- Java 17
- Spring Boot 4.1
- Gradle (wrapper 포함)
- JUnit 5
- H2 (로컬·테스트), PostgreSQL + Flyway (운영), Testcontainers (실제 DB 테스트, Docker 필요)

## 실행

```
./gradlew bootRun      # 애플리케이션 실행
./gradlew test         # 테스트
./gradlew build        # 빌드 (테스트 포함)
```

Windows PowerShell에서는 `.\gradlew`를 사용합니다.

## 개발 가이드라인

Claude Code 작업 규칙은 `CLAUDE.md`와 `.claude/skills/karpathy-guidelines/SKILL.md`에 있습니다.
출처: [forrestchang/andrej-karpathy-skills](https://github.com/forrestchang/andrej-karpathy-skills) (MIT).

문서 규칙: 여러 단계가 함께 늘리는 목록(API·상태 코드·🔒, 오류 메시지, 설정 키(`board.*`), 보안 로그 이벤트, 관리자 작업 기록의 action, 연쇄 삭제, 마이그레이션)은 한 곳에만 두고 나머지는 링크합니다. 기준 문서는 [`docs/00-overview.md`의 "문서 규칙"](docs/00-overview.md#문서-규칙)에 있고, `DocsConsistencyTest`가 `./gradlew test`에서 기준 문서와 코드를 맞춰 봅니다.
