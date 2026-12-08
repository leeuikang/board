package org.board.member.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 이메일 변경 요청(docs/32). 새 이메일은 가입과 같은 규칙이고, 현재 비밀번호로 다시 확인한다. */
public record EmailChangeRequest(
        @NotBlank(message = "이메일은 필수입니다.")
        @Email(message = "이메일 형식이 올바르지 않습니다.")
        @Size(max = 255, message = "이메일은 255자 이하여야 합니다.") // DB 컬럼 길이
        String newEmail,

        @NotBlank(message = "비밀번호는 필수입니다.")
        String password
) {
}
