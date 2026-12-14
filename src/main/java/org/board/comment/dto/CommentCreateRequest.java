package org.board.comment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * parentId가 있으면 그 댓글의 답글이다(없으면 최상위 댓글). 답글에 단 답글은 최상위 댓글에 붙는다.
 * mentionIds는 부를 회원의 id(docs/38). 빼도 된다.
 */
public record CommentCreateRequest(
        @NotBlank(message = "본문은 필수입니다.")
        @Size(max = 500, message = "본문은 500자 이하여야 합니다.")
        String content,
        Long parentId,

        @Size(max = 5, message = "멘션은 5명까지 할 수 있습니다.")
        List<@NotNull(message = "멘션할 회원 id가 올바르지 않습니다.")
                @Positive(message = "멘션할 회원 id가 올바르지 않습니다.") Long> mentionIds
) {

    /** 멘션 없이 쓴다. */
    public CommentCreateRequest(String content, Long parentId) {
        this(content, parentId, null);
    }
}
