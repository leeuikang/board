package org.board.global.exception;

/** 429 응답. 다시 시도할 수 있을 때까지 남은 초를 Retry-After 헤더로 알려 준다(docs/20). */
public class RateLimitException extends BusinessException {

    private final long retryAfterSeconds;

    public RateLimitException(ErrorCode errorCode, long retryAfterSeconds) {
        super(errorCode);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
