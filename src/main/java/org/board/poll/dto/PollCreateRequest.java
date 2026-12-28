package org.board.poll.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** 글 작성 본문의 poll(docs/54). multiple을 빼면 하나만 고르는 투표, endsAt을 빼면 마감이 없는 투표다. */
public record PollCreateRequest(
        @NotNull(message = "투표 항목은 필수입니다.")
        @Size(min = 2, max = 10, message = "투표 항목은 2개부터 10개까지여야 합니다.")
        List<@NotBlank(message = "투표 항목은 비울 수 없습니다.")
                @Size(max = 50, message = "투표 항목은 50자 이하여야 합니다.") String> options,

        Boolean multiple,

        Instant endsAt
) {
}
