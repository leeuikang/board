package org.board.report.dto;

import java.time.Instant;

/**
 * 신고 승인 결과(docs/41). resolvedCount는 승인한 신고 수.
 * suspendedUntil은 APPLIED면 새 끝 시각, KEPT면 그대로 둔 기존 끝 시각(영구 정지면 null), 그 밖에는 null이다.
 */
public record ReportResolveResponse(long resolvedCount, Suspension suspension, Instant suspendedUntil) {

    public enum Suspension {
        /** suspendDays를 보내지 않음. */
        NONE,
        /** 작성자를 정지함. */
        APPLIED,
        /** 이미 같거나 더 긴 정지(영구 포함) 중이라 그대로 둠. */
        KEPT,
        /** 작성자가 탈퇴해 건너뜀. */
        SKIPPED_WITHDRAWN
    }
}
