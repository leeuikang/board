package org.board.member.service;

import org.board.global.exception.ErrorCode;
import org.board.global.exception.RateLimitException;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class PasswordResetRateLimiterTest {

    LoginAttemptServiceTest.MutableClock clock = new LoginAttemptServiceTest.MutableClock();
    PasswordResetRateLimiter limiter = new PasswordResetRateLimiter(Duration.ofMinutes(1), 5, clock);

    @Test
    void 간격_안에_다시_요청하면_429이고_남은_초를_알려_준다() {
        limiter.acquire("a@x.com");
        clock.now = clock.now.plusSeconds(15);

        RateLimitException e = catchThrowableOfType(RateLimitException.class, () -> limiter.acquire("a@x.com"));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PASSWORD_RESET_RATE_LIMITED);
        assertThat(e.getRetryAfterSeconds()).isEqualTo(45);
    }

    @Test
    void 간격이_지나면_다시_요청할_수_있고_막힌_요청은_세지_않는다() {
        limiter.acquire("a@x.com");
        clock.now = clock.now.plusSeconds(30);
        catchThrowableOfType(RateLimitException.class, () -> limiter.acquire("a@x.com"));
        clock.now = clock.now.plusSeconds(30);

        assertThatCode(() -> limiter.acquire("a@x.com")).doesNotThrowAnyException();
    }

    @Test
    void 한_시간에_한도만큼_요청하면_가장_오래된_요청이_한_시간이_될_때까지_429() {
        for (int i = 0; i < 5; i++) {
            limiter.acquire("a@x.com");
            clock.now = clock.now.plus(Duration.ofMinutes(10));
        }
        // 첫 요청에서 50분이 지났다

        RateLimitException e = catchThrowableOfType(RateLimitException.class, () -> limiter.acquire("a@x.com"));
        assertThat(e.getRetryAfterSeconds()).isEqualTo(600);

        clock.now = clock.now.plus(Duration.ofMinutes(10));
        assertThatCode(() -> limiter.acquire("a@x.com")).doesNotThrowAnyException();
    }

    @Test
    void 이메일마다_따로_센다() {
        limiter.acquire("a@x.com");

        assertThatCode(() -> limiter.acquire("b@x.com")).doesNotThrowAnyException();
    }
}
