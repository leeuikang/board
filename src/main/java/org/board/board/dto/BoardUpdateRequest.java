package org.board.board.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 코드는 바꿀 수 없다. adminOnly를 빠뜨려 공지 게시판이 풀리지 않도록 필수로 받는다. */
public record BoardUpdateRequest(
        @NotBlank(message = "게시판 이름은 필수입니다.")
        @Size(max = 30, message = "게시판 이름은 30자 이하여야 합니다.")
        String name,

        @NotNull(message = "adminOnly는 필수입니다.")
        Boolean adminOnly
) {
}
