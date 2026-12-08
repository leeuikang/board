package org.board.member.service;

import org.board.global.exception.ErrorCode;
import org.board.global.exception.RateLimitException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 이메일 변경 요청 제한(docs/32). 세는 방식은 29와 같은 부모 클래스라 EmailVerificationRateLimiterTest가 자세히 본다. */
class EmailChangeRateLimiterTest {

    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

    private Instant now = START;
    private final EmailChangeRateLimiter limiter = new EmailChangeRateLimiter(Duration.ofMinutes(1), 5,
            new Clock() {
                @Override
                public ZoneOffset getZone() {
                    return ZoneOffset.UTC;
                }

                @Override
                public Clock withZone(java.time.ZoneId zone) {
                    return this;
                }

                @Override
                public Instant instant() {
                    return now;
                }
            });

    @Test
    void 일분에_한_번_한_시간에_다섯_번이고_넘으면_이메일_변경_오류_코드() {
        limiter.acquire(1L);
        now = START.plusSeconds(10);
        RateLimitException tooSoon = catchThrowableOfType(RateLimitException.class, () -> limiter.acquire(1L));
        assertThat(tooSoon.getErrorCode()).isEqualTo(ErrorCode.EMAIL_CHANGE_RATE_LIMITED);
        assertThat(tooSoon.getRetryAfterSeconds()).isEqualTo(50);

        for (int i = 1; i < 5; i++) {
            now = START.plus(Duration.ofMinutes(i));
            limiter.acquire(1L);
        }
        now = START.plus(Duration.ofMinutes(10));
        RateLimitException hourly = catchThrowableOfType(RateLimitException.class, () -> limiter.acquire(1L));
        assertThat(hourly.getRetryAfterSeconds()).isEqualTo(50 * 60);
    }
}
