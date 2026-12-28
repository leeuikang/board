package org.board.message.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** recipientId는 받는 회원의 id(글·댓글의 authorId, docs/27). */
public record MessageSendRequest(
        @NotNull(message = "받는 회원은 필수입니다.")
        Long recipientId,

        @NotBlank(message = "내용은 필수입니다.")
        @Size(max = 1000, message = "내용은 1000자 이하여야 합니다.")
        String content
) {
}
