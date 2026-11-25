package org.board.report.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.board.report.domain.ReportReason;

/** 사유가 ETC면 설명이 필수다(서비스에서 확인). */
public record ReportCreateRequest(
        @NotNull(message = "신고 사유는 필수입니다.")
        ReportReason reason,

        @Size(max = 200, message = "설명은 200자 이하여야 합니다.")
        String detail
) {
}
