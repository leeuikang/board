package org.board.poll.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 고른 항목 전체. 이전에 고른 것을 이 값으로 바꾼다. */
public record PollVoteRequest(
        @NotEmpty(message = "투표할 항목을 골라 주세요.")
        @Size(max = 10, message = "투표할 항목은 10개 이하여야 합니다.")
        List<@NotNull(message = "투표할 항목 id가 올바르지 않습니다.") Long> optionIds
) {
}
