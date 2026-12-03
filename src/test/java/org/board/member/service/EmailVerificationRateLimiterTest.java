package org.board.member.service;

import org.board.global.exception.RateLimitException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailVerificationRateLimiterTest {

    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

    /** 시각을 테스트가 정한다. */
    private static class MutableClock extends Clock {
        Instant now = START;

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
    }

    private final MutableClock clock = new MutableClock();
    private final EmailVerificationRateLimiter limiter =
            new EmailVerificationRateLimiter(Duration.ofMinutes(1), 5, clock);

    private static long retryAfter(Runnable call) {
        try {
            call.run();
        } catch (RateLimitException e) {
            return e.getRetryAfterSeconds();
        }
        throw new AssertionError("429가 아니었습니다");
    }

    @Test
    void 간격_안의_두_번째는_429이고_남은_초를_알려준다() {
        limiter.acquire(1L);
        clock.now = START.plusSeconds(20);

        assertThat(retryAfter(() -> limiter.acquire(1L))).isEqualTo(40);
        limiter.acquire(2L); // 회원마다 따로 센다
        clock.now = START.plusSeconds(60);
        limiter.acquire(1L);
    }

    @Test
    void 한_시간에_다섯_번을_넘으면_가장_오래된_발송이_한_시간_지날_때까지_429() {
        for (int i = 0; i < 5; i++) {
            clock.now = START.plus(Duration.ofMinutes(i * 2L));
            limiter.acquire(1L);
        }
        clock.now = START.plus(Duration.ofMinutes(20));

        assertThat(retryAfter(() -> limiter.acquire(1L))).isEqualTo(40 * 60);
        clock.now = START.plus(Duration.ofHours(1));
        limiter.acquire(1L);
    }

    @Test
    void 되돌린_발송은_세지_않는다() {
        Instant acquired = limiter.acquire(1L);
        limiter.release(1L, acquired);

        limiter.acquire(1L); // 되돌렸으므로 간격 안이어도 된다
        assertThatThrownBy(() -> limiter.acquire(1L)).isInstanceOf(RateLimitException.class);
        clock.now = START.plusSeconds(60);
        limiter.acquire(1L);
    }

    @Test
    void 기록이_많아지면_한_시간_지난_기록을_정리하고_다음_정리는_두_배가_될_때까지_미룬다() {
        for (long id = 1; id <= 10_001; id++) {
            limiter.acquire(id);
        }
        clock.now = START.plus(Duration.ofHours(1));

        limiter.acquire(20_000L); // 1만을 넘었으므로 이 요청이 지난 기록을 지운다
        assertThat(limiter.trackedMembers()).isEqualTo(1);

        for (long id = 30_000; id < 30_000 + 10_000; id++) {
            limiter.acquire(id); // 다음 정리 기준(1만) 안이라 훑지 않는다
        }
        assertThat(limiter.trackedMembers()).isEqualTo(10_001);
    }
}
