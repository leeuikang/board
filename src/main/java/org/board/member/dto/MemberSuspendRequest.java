package org.board.member.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 회원 정지(docs/21). days를 빼면 영구 정지다. */
public record MemberSuspendRequest(
        @NotBlank(message = "이메일은 필수입니다.")
        @Email(message = "이메일 형식이 올바르지 않습니다.")
        @Size(max = 255, message = "이메일은 255자 이하여야 합니다.")
        String email,

        @Min(value = 1, message = "정지 기간은 1일 이상이어야 합니다.")
        @Max(value = 365, message = "정지 기간은 365일 이하여야 합니다.")
        Integer days,

        @NotBlank(message = "정지 사유는 필수입니다.")
        @Size(max = 200, message = "정지 사유는 200자 이하여야 합니다.")
        String reason
) {
}
