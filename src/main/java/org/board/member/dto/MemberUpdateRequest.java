package org.board.member.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 보낸 필드만 바꾼다(docs/53). bio가 비었으면 자기소개를 지운다. 둘 다 없으면 서비스가 400을 낸다. */
public record MemberUpdateRequest(
        // null(보내지 않음)은 통과하고, 그 밖에는 @NotBlank와 같게 본다
        @Pattern(regexp = "(?s).*[^\\x00-\\x20].*", message = "닉네임은 필수입니다.")
        @Size(max = 20, message = "닉네임은 20자 이하여야 합니다.")
        String nickname,

        @Size(max = 200, message = "자기소개는 200자 이하여야 합니다.")
        String bio
) {
}
