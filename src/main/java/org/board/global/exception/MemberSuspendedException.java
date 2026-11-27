package org.board.global.exception;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** 정지된 회원의 쓰기 요청, 정지 중에 탈퇴한 이메일의 재가입(docs/21). 403이고 메시지에 정지 끝 시각(UTC)을 담는다. */
public class MemberSuspendedException extends BusinessException {

    /** until이 null이면 영구 정지. */
    public MemberSuspendedException(Instant until) {
        this(ErrorCode.MEMBER_SUSPENDED, until);
    }

    public MemberSuspendedException(ErrorCode errorCode, Instant until) {
        super(errorCode, errorCode.getMessage()
                + (until == null ? " (영구 정지)" : " (" + until.truncatedTo(ChronoUnit.SECONDS) + " 까지)"));
    }
}
