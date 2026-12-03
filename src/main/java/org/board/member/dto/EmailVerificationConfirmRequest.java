package org.board.member.dto;

import jakarta.validation.constraints.NotBlank;

public record EmailVerificationConfirmRequest(
        @NotBlank(message = "토큰은 필수입니다.")
        String token
) {
}
