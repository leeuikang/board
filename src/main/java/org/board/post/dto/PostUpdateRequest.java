package org.board.post.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * board를 주면 그 게시판으로 옮기고, 빼면 그대로 둔다(docs/23).
 * attachmentIds를 주면 첨부를 그 목록으로 바꾸고(빈 배열이면 모두 뗌), 빼면 그대로 둔다(docs/42).
 */
public record PostUpdateRequest(
        @Size(max = 20, message = "게시판 코드는 20자 이하여야 합니다.")
        String board,

        @NotBlank(message = "제목은 필수입니다.")
        @Size(max = 100, message = "제목은 100자 이하여야 합니다.")
        String title,

        @NotBlank(message = "본문은 필수입니다.")
        @Size(max = 5000, message = "본문은 5000자 이하여야 합니다.")
        String content,

        // 개수 한도(board.attachment.max-per-post)는 서비스가 본다
        List<@NotNull(message = "파일 id가 올바르지 않습니다.")
                @Positive(message = "파일 id가 올바르지 않습니다.") Long> attachmentIds
) {

    /** 첨부를 바꾸지 않는다. */
    public PostUpdateRequest(String board, String title, String content) {
        this(board, title, content, null);
    }
}
