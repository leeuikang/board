# 17. 댓글 신고

회원이 댓글도 신고할 수 있게 합니다. 13에서 "이번에는 글만"으로 미룬 항목입니다.
지금은 문제 댓글을 관리자가 우연히 보거나 글 신고 설명으로 알게 될 때만 지울 수 있습니다.

| 기능 | 메서드 | URL | 성공 | 실패 |
| --- | --- | --- | --- | --- |
| 댓글 신고 | POST | /api/comments/{id}/reports | 204 | 400 검증 실패·자기 댓글, 401, 403 정지된 회원(21 이후)·이메일 미인증(29 이후), 404, 409 이미 신고 |
| 댓글 신고 목록 (관리자) | GET | /api/admin/reports/comments?page=&size= | 200 + 페이지 | 400 페이지 값, 401, 403 |
| 댓글 신고 기각 (관리자) | POST | /api/admin/reports/comments/{commentId}/dismiss | 204 | 401, 403, 404 |

본문은 글 신고와 같습니다: `{"reason": "SPAM", "detail": "..."}`(사유 `SPAM`·`ABUSE`·`ILLEGAL`·`ETC`, 설명 200자 이하, `ETC`면 설명 필수).

## 규칙 (13의 글 신고를 그대로 따름)

- 한 회원은 한 댓글을 한 번만 신고합니다(`unique(comment_id, member_id)`). 두 번째는 409입니다.
- 자기 댓글은 신고할 수 없습니다(400).
- 신고는 회원을 가리키는 행을 만드는 쓰기이므로 **회원 → 글** 순서로 잠급니다(10). 댓글이 달린 글을 잠그므로 댓글 삭제·글 삭제와 겹쳐도 차례로 처리됩니다.
- 댓글을 지우면 그 댓글의 신고도 함께 지워집니다(FK `ON DELETE CASCADE`). 글을 지우면 댓글과 함께 지워집니다.
- 관리자가 댓글을 지우면 신고가 사라지고, 문제없으면 기각해 처리됨(`dismissedAt`)으로 바꿉니다. 기각은 보안 로그 `COMMENT_REPORTS_DISMISSED`(adminId·commentId·기각한 수)로 남깁니다. (40 이후) 작업 기록에도 `COMMENT_REPORTS_DISMISSED`(detail `count=N`, 숨김을 풀었으면 `, unhidden`)로 남고, 관리자의 남의 댓글 삭제는 `COMMENT_DELETED`로 남습니다(40). (41 이후) 문제 있는 댓글은 신고 승인(`POST /api/admin/reports/comments/{commentId}/resolve`)으로 지우면서 작성자를 정지할 수 있습니다. 지우는 방식은 관리자 삭제와 같습니다(41).
- 탈퇴한 회원이 한 신고는 남깁니다(13과 같음).
- 신고 목록은 댓글 단위로 묶습니다: 댓글 id·글 id·댓글 내용·작성자, 처리되지 않은 신고 수, 사유별 수, 가장 최근 신고 시각. 최근 신고 순입니다.

## 결정

- 저장은 **새 테이블 `comment_report`**(`V8__comment_report.sql`). `post_report`와 같은 구조이고 FK `ON DELETE CASCADE`로 댓글·글 삭제와 함께 지워진다. 서비스는 `ReportService`에 댓글 신고 메서드를 더했다(`reportComment`·`findPendingComments`·`dismissComment`).
- **삭제 표시된 댓글(15)을 신고하면 404.** 답글이 있는 댓글이 삭제 표시될 때 그 댓글의 처리되지 않은 신고는 처리됨(`dismissedAt`)으로 바뀐다(행은 남음). 같은 글 잠금 안에서 처리한다.
- 관리자 목록은 **글 신고와 따로 둔다**: `/api/admin/reports`는 글, `/api/admin/reports/comments`는 댓글. 기존 응답은 바뀌지 않는다.
- 신고 사유·설명 규칙(`ETC`면 설명 필수, 앞뒤 공백 제거, 비면 null)은 글 신고와 같다.
- 목록 응답: `{commentId, postId, content, author, reportCount, reasonCounts, lastReportedAt}`. 신고자는 보여주지 않는다. 기각은 보안 로그 `COMMENT_REPORTS_DISMISSED adminId= commentId= count=`로 남긴다(댓글 내용은 남기지 않음).
- 잠금: 신고는 **회원 → 글** 순서로 잠근 뒤 댓글을 읽는다. 기각은 글만 잠근다(글 신고 기각과 같음). 없는 댓글은 404.

- (33 이후) 처리되지 않은 댓글 신고가 기준(가입 7일이 지난 회원의 신고 5개)에 이르면 댓글을 숨기고, 기각하면 숨김이 풀립니다. 신고 목록에 `hidden`이 들어갑니다. 자동 숨김은 `COMMENT_AUTO_HIDDEN`, 기각으로 풀리면 `COMMENT_UNHIDDEN`으로 남깁니다(33).

## 완료 기준

- [x] 댓글 신고·목록·기각이 위 표대로 응답한다
- [x] 같은 댓글을 두 번 신고하면 409, 자기 댓글은 400, 없는 댓글은 404
- [x] 댓글·글을 지우면 그 댓글의 신고도 함께 지워진다
- [x] 정한 경우: 삭제 표시된 댓글은 신고할 수 없고, 삭제 표시될 때 기존 신고가 처리된다
- [x] 관리자가 아니면 목록·기각이 403, 기각은 보안 로그에 남는다
- [x] 댓글 삭제와 신고가 겹쳐도 500이 아니고 지워진 댓글의 신고가 남지 않는다 (동시성 테스트)
- [x] `./gradlew test` 전체 통과
