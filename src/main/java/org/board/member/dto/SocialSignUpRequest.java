package org.board.member.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 소셜 가입의 마지막 단계(docs/56). 이메일은 제공자가 준 값을 서버가 기억하고 있어 받지 않는다. */
public record SocialSignUpRequest(
        @NotBlank(message = "닉네임은 필수입니다.")
        @Size(max = 20, message = "닉네임은 20자 이하여야 합니다.")
        String nickname
) {
}
