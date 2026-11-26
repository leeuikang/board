package org.board.comment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** parentId가 있으면 그 댓글의 답글이다(없으면 최상위 댓글). 답글에 단 답글은 최상위 댓글에 붙는다. */
public record CommentCreateRequest(
        @NotBlank(message = "본문은 필수입니다.")
        @Size(max = 500, message = "본문은 500자 이하여야 합니다.")
        String content,
        Long parentId
) {
}
