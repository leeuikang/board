package org.board.member.service;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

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
    void 성공하면_횟수를_초기화한다() {
        service.recordFailure("a@x.com");
        service.recordFailure("a@x.com");
        service.reset("a@x.com");
        service.recordFailure("a@x.com");

        assertThat(service.isLocked("a@x.com")).isFalse();
    }
}
