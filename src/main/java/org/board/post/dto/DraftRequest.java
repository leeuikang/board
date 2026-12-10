package org.board.post.dto;

import jakarta.validation.constraints.Size;

/** 임시 저장·수정(docs/35). 덜 쓴 상태라 모두 비어도 되지만 제목이나 본문 중 하나는 있어야 한다(서비스에서 확인). 길이는 글과 같다. */
public record DraftRequest(
        @Size(max = 20, message = "게시판 코드는 20자 이하여야 합니다.")
        String board,

        @Size(max = 100, message = "제목은 100자 이하여야 합니다.")
        String title,

        @Size(max = 5000, message = "본문은 5000자 이하여야 합니다.")
        String content
) {
}
