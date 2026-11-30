package org.board.post.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** board를 주면 그 게시판으로 옮기고, 빼면 그대로 둔다(docs/23). */
public record PostUpdateRequest(
        @Size(max = 20, message = "게시판 코드는 20자 이하여야 합니다.")
        String board,

        @NotBlank(message = "제목은 필수입니다.")
        @Size(max = 100, message = "제목은 100자 이하여야 합니다.")
        String title,

        @NotBlank(message = "본문은 필수입니다.")
        @Size(max = 5000, message = "본문은 5000자 이하여야 합니다.")
        String content
) {
}
