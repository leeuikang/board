package org.board.global.exception;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** 정지된 회원의 쓰기 요청(docs/21). 403이고 메시지에 정지 끝 시각(UTC)을 담는다. */
public class MemberSuspendedException extends BusinessException {

    /** until이 null이면 영구 정지. */
    public MemberSuspendedException(Instant until) {
        super(ErrorCode.MEMBER_SUSPENDED, ErrorCode.MEMBER_SUSPENDED.getMessage()
                + (until == null ? " (영구 정지)" : " (" + until.truncatedTo(ChronoUnit.SECONDS) + " 까지)"));
    }
}
