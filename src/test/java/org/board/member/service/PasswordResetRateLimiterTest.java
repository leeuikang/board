package org.board.member.service;

import org.board.global.exception.ErrorCode;
import org.board.global.exception.RateLimitException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class PasswordResetRateLimiterTest {

    LoginAttemptServiceTest.MutableClock clock = new LoginAttemptServiceTest.MutableClock();
    PasswordResetRateLimiter limiter = new PasswordResetRateLimiter(Duration.ofMinutes(1), 5, 100_000, clock);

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

    @Test
    void 되돌린_요청은_세지_않아_바로_다시_요청할_수_있다() {
        Instant acquiredAt = limiter.acquire("a@x.com");

        limiter.release("a@x.com", acquiredAt);

        assertThatCode(() -> limiter.acquire("a@x.com")).doesNotThrowAnyException();
    }

    @Test
    void 되돌려도_같은_이메일의_다른_기록은_남는다() {
        PasswordResetRateLimiter two = new PasswordResetRateLimiter(Duration.ofMinutes(1), 2, 100_000, clock);
        two.acquire("a@x.com");
        clock.now = clock.now.plus(Duration.ofMinutes(2));
        Instant second = two.acquire("a@x.com");

        two.release("a@x.com", second);
        clock.now = clock.now.plus(Duration.ofMinutes(2));
        two.acquire("a@x.com"); // 되돌린 요청 대신 센다: 1시간에 2번째
        clock.now = clock.now.plus(Duration.ofMinutes(2));

        // 첫 기록이 남아 있으므로 한도(2번)에 닿았다
        assertThat(catchThrowableOfType(RateLimitException.class, () -> two.acquire("a@x.com"))).isNotNull();
    }

    @Test
    void 기록이_상한에_닿으면_처음_보는_이메일은_429이고_이미_있는_이메일은_규칙대로다() {
        PasswordResetRateLimiter small = new PasswordResetRateLimiter(Duration.ofMinutes(1), 5, 3, clock);
        small.acquire("a@x.com");
        small.acquire("b@x.com");
        small.acquire("c@x.com");

        RateLimitException e = catchThrowableOfType(RateLimitException.class, () -> small.acquire("new@x.com"));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PASSWORD_RESET_RATE_LIMITED);
        assertThat(e.getRetryAfterSeconds()).isEqualTo(60);

        clock.now = clock.now.plus(Duration.ofMinutes(1));
        assertThatCode(() -> small.acquire("a@x.com")).doesNotThrowAnyException();
    }

    @Test
    void 상한에_닿아도_1시간이_지난_기록이_정리되면_새_이메일을_받는다() {
        PasswordResetRateLimiter small = new PasswordResetRateLimiter(Duration.ofMinutes(1), 5, 2, clock);
        small.acquire("a@x.com");
        small.acquire("b@x.com");
        assertThat(catchThrowableOfType(RateLimitException.class, () -> small.acquire("c@x.com"))).isNotNull();

        clock.now = clock.now.plus(Duration.ofHours(1));

        assertThatCode(() -> small.acquire("c@x.com")).doesNotThrowAnyException();
    }
}
