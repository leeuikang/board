package org.board.report.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * 신고 승인(docs/41). 둘 다 빼면 삭제만 한다(쪽지 신고(docs/57)는 삭제 없이 처리됨으로만 바꾼다). 범위는 회원 정지(docs/21)와 같고,
 * suspendDays와 reason은 함께 보내야 한다(서비스에서 확인).
 */
public record ReportResolveRequest(
        @Min(value = 1, message = "정지 기간은 1일 이상이어야 합니다.")
        @Max(value = 365, message = "정지 기간은 365일 이하여야 합니다.")
        Integer suspendDays,

        @Size(max = 200, message = "정지 사유는 200자 이하여야 합니다.")
        String reason
) {
}
