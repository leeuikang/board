package org.board.member.service;

import org.board.global.exception.ErrorCode;
import org.board.global.exception.RateLimitException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@ExtendWith(OutputCaptureExtension.class)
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

    private static final String FULL_WARNING = "비밀번호 재설정 요청 기록이 상한";

    private static void fill(PasswordResetRateLimiter target, String prefix, int count) {
        for (int i = 0; i < count; i++) {
            target.acquire(prefix + i + "@x.com");
        }
    }

    private static int countOf(CapturedOutput output, String text) {
        return output.toString().split(text, -1).length - 1;
    }

    @Test
    void 기록이_1만_개를_넘으면_다음_요청에서_1시간이_지난_기록을_정리한다() {
        fill(limiter, "old", 10_001);
        clock.now = clock.now.plus(Duration.ofHours(1));

        limiter.acquire("new@x.com");

        assertThat(limiter.trackedEmails()).isEqualTo(1);
    }

    @Test
    void 정리한_뒤에는_남은_크기의_두_배를_넘을_때까지_다시_정리하지_않는다() {
        fill(limiter, "old", 10_001);
        limiter.acquire("trigger@x.com"); // 정리: 지울 것이 없어 10,001개가 남고, 다음 기준은 20,002개
        clock.now = clock.now.plus(Duration.ofHours(1));

        limiter.acquire("next@x.com");

        // 1시간이 지나 모두 지울 수 있지만 기준(20,002)을 넘지 않아 훑지 않는다
        assertThat(limiter.trackedEmails()).isEqualTo(10_003);
    }

    @Test
    void 가득_찬_동안에는_요청_간격이_지나야_다시_정리한다() {
        PasswordResetRateLimiter small = new PasswordResetRateLimiter(Duration.ofMinutes(10), 5, 2, clock);
        small.acquire("a@x.com");
        clock.now = clock.now.plus(Duration.ofMinutes(55));
        small.acquire("b@x.com");
        // 가득 참: 정리하지만 지울 것이 없다. 다음 정리는 10분 뒤
        assertThat(catchThrowableOfType(RateLimitException.class, () -> small.acquire("c@x.com"))).isNotNull();

        clock.now = clock.now.plus(Duration.ofMinutes(6)); // a는 1시간이 지났지만 아직 정리할 때가 아니다
        assertThat(catchThrowableOfType(RateLimitException.class, () -> small.acquire("c@x.com"))).isNotNull();

        clock.now = clock.now.plus(Duration.ofMinutes(4)); // 정리할 때: a가 지워져 자리가 난다
        assertThatCode(() -> small.acquire("c@x.com")).doesNotThrowAnyException();
    }

    @Test
    void 가득_찬_동안_경고는_요청_간격마다_한_줄만_남는다(CapturedOutput output) {
        PasswordResetRateLimiter small = new PasswordResetRateLimiter(Duration.ofMinutes(1), 5, 2, clock);
        fill(small, "full", 2);

        for (int i = 0; i < 5; i++) {
            catchThrowableOfType(RateLimitException.class, () -> small.acquire("new@x.com"));
        }
        assertThat(countOf(output, FULL_WARNING)).isEqualTo(1);

        clock.now = clock.now.plus(Duration.ofMinutes(1));
        catchThrowableOfType(RateLimitException.class, () -> small.acquire("new@x.com"));
        assertThat(countOf(output, FULL_WARNING)).isEqualTo(2);
    }

    @Test
    void 동시에_와도_정리는_한_스레드만_하고_경고도_한_줄이다(CapturedOutput output) throws Exception {
        PasswordResetRateLimiter full = new PasswordResetRateLimiter(Duration.ofMinutes(1), 5, 50_000, clock);
        fill(full, "full", 50_000);
        // 채우는 동안 두 배 정리가 돌아 다음 정리 시각이 간격 뒤로 밀렸다. 정리할 때가 되도록 넘긴다
        clock.now = clock.now.plus(Duration.ofMinutes(1));
        int threads = 16;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        // 회귀로 교착이 생겨도 빌드가 멈추지 않고 실패하도록 기다리는 시간을 정하고, 스레드는 반드시 정리한다
        try {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String email = "race" + i + "@x.com";
                results.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return catchThrowableOfType(RateLimitException.class, () -> full.acquire(email));
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> result : results) {
                assertThat(result.get(10, TimeUnit.SECONDS)).isNotNull(); // 가득 차 있어 모두 429
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(countOf(output, FULL_WARNING)).isEqualTo(1);
    }
}
