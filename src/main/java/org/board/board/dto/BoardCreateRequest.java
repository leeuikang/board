package org.board.board.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** adminOnly를 빼면 false다(Jackson 3은 빠진 primitive를 거부하므로 Boolean으로 받는다). */
public record BoardCreateRequest(
        @NotBlank(message = "게시판 코드는 필수입니다.")
        @Pattern(regexp = "[A-Z][A-Z0-9_]{0,19}", message = "게시판 코드는 영문 대문자로 시작하고 대문자·숫자·_로 20자 이하여야 합니다.")
        String code,

        @NotBlank(message = "게시판 이름은 필수입니다.")
        @Size(max = 30, message = "게시판 이름은 30자 이하여야 합니다.")
        String name,

        Boolean adminOnly
) {

    public BoardCreateRequest {
        if (adminOnly == null) {
            adminOnly = false;
        }
    }
}
