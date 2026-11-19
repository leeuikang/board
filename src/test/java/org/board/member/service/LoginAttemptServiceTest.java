package org.board.member.service;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptServiceTest {

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

        @Override
        public java.time.ZoneId getZone() {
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

    MutableClock clock = new MutableClock();
    LoginAttemptService service = new LoginAttemptService(3, Duration.ofMinutes(5), clock);

    @Test
    void 기준_횟수_전에는_막지_않고_도달하면_막는다() {
        service.recordFailure("a@x.com");
        service.recordFailure("a@x.com");
        assertThat(service.isLocked("a@x.com")).isFalse();

        service.recordFailure("a@x.com");
        assertThat(service.isLocked("a@x.com")).isTrue();
    }

    @Test
    void 이메일별로_따로_센다() {
        for (int i = 0; i < 3; i++) {
            service.recordFailure("a@x.com");
        }
        assertThat(service.isLocked("b@x.com")).isFalse();
    }

    @Test
    void 잠금_시간이_지나면_풀리고_횟수는_처음부터_센다() {
        for (int i = 0; i < 3; i++) {
            service.recordFailure("a@x.com");
        }
        clock.now = clock.now.plus(Duration.ofMinutes(5));
        assertThat(service.isLocked("a@x.com")).isFalse();

        service.recordFailure("a@x.com");
        service.recordFailure("a@x.com");
        assertThat(service.isLocked("a@x.com")).isFalse();
    }

    @Test
    void tryAcquire는_기준_횟수까지만_통과시키고_막힌_동안에는_잠금을_연장하지_않는다() {
        for (int i = 0; i < 3; i++) {
            assertThat(service.tryAcquire("a@x.com")).isTrue();
        }
        assertThat(service.tryAcquire("a@x.com")).isFalse();
        assertThat(service.isLocked("a@x.com")).isTrue();

        clock.now = clock.now.plus(Duration.ofMinutes(4));
        assertThat(service.tryAcquire("a@x.com")).isFalse();
        clock.now = clock.now.plus(Duration.ofMinutes(1)); // 마지막으로 센 시도로부터 5분
        assertThat(service.tryAcquire("a@x.com")).isTrue();
    }

    @Test
    void tryAcquire는_동시에_불러도_기준_횟수만큼만_통과시킨다() throws Exception {
        int threads = 30;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return service.tryAcquire("a@x.com");
            }));
        }
        start.countDown();
        int acquired = 0;
        for (Future<Boolean> result : results) {
            if (result.get(10, TimeUnit.SECONDS)) {
                acquired++;
            }
        }
        pool.shutdown();

        assertThat(acquired).isEqualTo(3);
    }

    @Test
    void 성공하면_횟수를_초기화한다() {
        service.recordFailure("a@x.com");
        service.recordFailure("a@x.com");
        service.reset("a@x.com");
        service.recordFailure("a@x.com");

        assertThat(service.isLocked("a@x.com")).isFalse();
    }
}
