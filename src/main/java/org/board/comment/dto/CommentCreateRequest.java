package org.board.comment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CommentCreateRequest(
        @NotBlank(message = "본문은 필수입니다.")
        @Size(max = 500, message = "본문은 500자 이하여야 합니다.")
        String content,

        @NotBlank(message = "작성자는 필수입니다.")
        @Size(max = 20, message = "작성자는 20자 이하여야 합니다.")
        String author
) {
}
