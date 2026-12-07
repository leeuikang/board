package org.board.post.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class ViewCountDeduplicatorTest {

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static final String FULL_WARNING = "조회 기록이 상한";

    MutableClock clock = new MutableClock();
    ViewCountDeduplicator deduplicator = new ViewCountDeduplicator(Duration.ofHours(1), 100_000, clock);

    @Test
    void 기간_안에_다시_보면_세지_않고_기간이_지나면_다시_센다() {
        assertThat(deduplicator.acquire(1L, "m:a@x.com")).isNotNull();
        clock.now = clock.now.plus(Duration.ofMinutes(59));
        assertThat(deduplicator.acquire(1L, "m:a@x.com")).isNull();

        clock.now = clock.now.plus(Duration.ofMinutes(1));
        assertThat(deduplicator.acquire(1L, "m:a@x.com")).isNotNull();
    }

    @Test
    void 기간은_센_때부터다_세지_않은_조회는_기간을_늘리지_않는다() {
        deduplicator.acquire(1L, "ip:1.1.1.1");
        clock.now = clock.now.plus(Duration.ofMinutes(30));
        deduplicator.acquire(1L, "ip:1.1.1.1"); // 세지 않음
        clock.now = clock.now.plus(Duration.ofMinutes(30));

        assertThat(deduplicator.acquire(1L, "ip:1.1.1.1")).isNotNull();
    }

    @Test
    void 글과_사람마다_따로_센다() {
        deduplicator.acquire(1L, "m:a@x.com");

        assertThat(deduplicator.acquire(2L, "m:a@x.com")).isNotNull();
        assertThat(deduplicator.acquire(1L, "m:b@x.com")).isNotNull();
        assertThat(deduplicator.acquire(1L, "ip:1.1.1.1")).isNotNull();
        assertThat(deduplicator.acquire(1L, "ip:2.2.2.2")).isNotNull();
    }

    @Test
    void 되돌린_조회는_바로_다시_센다() {
        Instant acquiredAt = deduplicator.acquire(1L, "m:a@x.com");

        deduplicator.release(1L, "m:a@x.com", acquiredAt);

        assertThat(deduplicator.acquire(1L, "m:a@x.com")).isNotNull();
    }

    @Test
    void 가득_차면_처음_보는_조합은_기록하지_않고_세고_이미_있는_조합은_규칙대로다() {
        ViewCountDeduplicator small = new ViewCountDeduplicator(Duration.ofHours(1), 2, clock);
        small.acquire(1L, "m:a@x.com");
        small.acquire(2L, "m:a@x.com");

        assertThat(small.acquire(3L, "m:a@x.com")).isNotNull();
        assertThat(small.acquire(3L, "m:a@x.com")).isNotNull(); // 기록하지 않아 다시 센다
        assertThat(small.trackedViews()).isEqualTo(2);
        assertThat(small.acquire(1L, "m:a@x.com")).isNull();
    }

    @Test
    void 가득_차도_기간이_지난_기록이_정리되면_새_조합을_기록한다() {
        ViewCountDeduplicator small = new ViewCountDeduplicator(Duration.ofHours(1), 2, clock);
        small.acquire(1L, "m:a@x.com");
        small.acquire(2L, "m:a@x.com");
        clock.now = clock.now.plus(Duration.ofHours(1));

        small.acquire(3L, "m:a@x.com");

        assertThat(small.trackedViews()).isEqualTo(1);
        assertThat(small.acquire(3L, "m:a@x.com")).isNull();
    }

    @Test
    void 기록이_1만_개를_넘으면_다음_조회에서_기간이_지난_기록을_정리한다() {
        fill(deduplicator, 10_001);
        clock.now = clock.now.plus(Duration.ofHours(1));

        deduplicator.acquire(1L, "m:new@x.com");

        assertThat(deduplicator.trackedViews()).isEqualTo(1);
    }

    @Test
    void 정리한_뒤에는_남은_크기의_두_배를_넘을_때까지_다시_정리하지_않는다() {
        fill(deduplicator, 10_001);
        deduplicator.acquire(1L, "m:trigger@x.com"); // 정리: 지울 것이 없어 10,001개가 남고, 다음 기준은 20,002개
        clock.now = clock.now.plus(Duration.ofHours(1));

        deduplicator.acquire(1L, "m:next@x.com");

        assertThat(deduplicator.trackedViews()).isEqualTo(10_003);
    }

    @Test
    void 가득_찬_동안_경고는_1분마다_한_줄만_남는다(CapturedOutput output) {
        ViewCountDeduplicator small = new ViewCountDeduplicator(Duration.ofHours(1), 2, clock);
        fill(small, 2);

        for (int i = 0; i < 5; i++) {
            small.acquire(99L, "m:new@x.com");
        }
        assertThat(countOf(output)).isEqualTo(1);

        clock.now = clock.now.plus(Duration.ofMinutes(1));
        small.acquire(99L, "m:new@x.com");
        assertThat(countOf(output)).isEqualTo(2);
    }

    @Test
    void 같은_사람이_같은_글을_동시에_여러_번_봐도_한_번만_센다() throws Exception {
        int threads = 16;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Instant>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return deduplicator.acquire(1L, "ip:1.1.1.1");
                }));
            }
            start.countDown();
            int counted = 0;
            for (Future<Instant> result : results) {
                if (result.get(10, TimeUnit.SECONDS) != null) {
                    counted++;
                }
            }
            assertThat(counted).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    private static void fill(ViewCountDeduplicator target, int count) {
        for (int i = 0; i < count; i++) {
            target.acquire((long) i, "ip:fill");
        }
    }

    private static int countOf(CapturedOutput output) {
        return output.toString().split(FULL_WARNING, -1).length - 1;
    }
}
