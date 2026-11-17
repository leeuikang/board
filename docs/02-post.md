# 02. 게시글 (post)

게시글은 제목·본문·작성자·작성시각·수정시각을 갖고, 목록은 최신순 10개씩 페이지로 보여줍니다.
회원 기능 전까지 작성자는 요청에서 문자열로 받습니다.

| 기능 | 메서드 | 경로 | 성공 응답 |
| --- | --- | --- | --- |
| 작성 | POST | /api/posts | 201 + 생성된 글 |
| 목록 | GET | /api/posts?page=0&size=10 | 200 + 페이지 |
| 상세 | GET | /api/posts/{id} | 200 + 글 |
| 수정 | PUT | /api/posts/{id} | 200 + 수정된 글 |
| 삭제 | DELETE | /api/posts/{id} | 204 |

검증 규칙: 제목은 1–100자, 본문은 1–5000자. 없는 id는 404, 검증 실패는 400을 돌려줍니다.
목록의 `page`는 0–10,000,000, `size`는 1–100이고 범위를 벗어나면 400입니다(`page × size`가 int 범위를 넘어 500이 나는 것을 막기 위한 상한).

수정·삭제는 글을 잠그고 처리합니다(00의 "동시 요청 처리"). 삭제와 동시에 들어온 수정은 삭제보다 먼저 처리되면 200, 늦으면 404입니다.

01에서 미룬 작업: 깨진 JSON(`HttpMessageNotReadableException`)과 경로 타입 불일치(`/api/posts/abc`, `MethodArgumentTypeMismatchException`)도 `{status, message}` 형식의 400으로 응답하게 `GlobalExceptionHandler`에 추가합니다.

## 완료 기준

- [x] 다섯 엔드포인트가 위 표대로 응답한다
- [x] 검증 실패 400, 없는 글 404 테스트가 통과한다
- [x] `./gradlew test` 전체 통과
