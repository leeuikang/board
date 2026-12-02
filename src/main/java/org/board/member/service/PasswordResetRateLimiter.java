package org.board.member.service;

import org.board.global.exception.ErrorCode;
import org.board.global.exception.RateLimitException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 이메일별 재설정 메일 요청을 메모리에 센다(docs/28): 직전 요청에서 간격(1분)이 지나야 하고, 1시간에 한도(5번)까지.
 * 가입 여부를 드러내지 않도록 없는 이메일도 똑같이 센다. 확인과 기록을 한 번에 해 동시 요청도 한도까지만 통과한다.
 * 앱을 재시작하면 초기화되고 서버가 여러 대면 공유되지 않는다(09·20과 같음).
 */
@Service
public class PasswordResetRateLimiter {

    private static final Duration HOUR = Duration.ofHours(1);
    /** 이 개수를 넘으면 1시간이 지난 기록을 정리한다. */
    private static final int CLEANUP_THRESHOLD = 10_000;

    private final ConcurrentHashMap<String, Deque<Instant>> requests = new ConcurrentHashMap<>();
    private final Duration interval;
    private final int hourlyLimit;
    private final Clock clock;

    @Autowired
    public PasswordResetRateLimiter(@Value("${board.password-reset.request-interval:1m}") Duration interval,
                                    @Value("${board.password-reset.hourly-limit:5}") int hourlyLimit) {
        this(interval, hourlyLimit, Clock.systemUTC());
    }

    PasswordResetRateLimiter(Duration interval, int hourlyLimit, Clock clock) {
        this.interval = interval;
        this.hourlyLimit = hourlyLimit;
        this.clock = clock;
    }

    /** 허용되면 이 요청을 기록한다. 아니면 기록하지 않고 {@link RateLimitException}. */
    public void acquire(String email) {
        Instant now = clock.instant();
        cleanUpIfLarge(now);
        long[] retryAfter = {0};
        requests.compute(email, (key, times) -> {
            Deque<Instant> recent = (times == null) ? new ArrayDeque<>() : times;
            prune(recent, now);
            if (!recent.isEmpty() && now.isBefore(recent.peekLast().plus(interval))) {
                retryAfter[0] = secondsUntil(recent.peekLast().plus(interval), now);
            } else if (recent.size() >= hourlyLimit) {
                retryAfter[0] = secondsUntil(recent.peekFirst().plus(HOUR), now);
            } else {
                recent.addLast(now);
            }
            return recent.isEmpty() ? null : recent;
        });
        if (retryAfter[0] > 0) {
            throw new RateLimitException(ErrorCode.PASSWORD_RESET_RATE_LIMITED, retryAfter[0]);
        }
    }

    private static void prune(Deque<Instant> times, Instant now) {
        while (!times.isEmpty() && !now.isBefore(times.peekFirst().plus(HOUR))) {
            times.pollFirst();
        }
    }

    private void cleanUpIfLarge(Instant now) {
        if (requests.size() > CLEANUP_THRESHOLD) {
            requests.keySet().forEach(key -> requests.computeIfPresent(key, (k, times) -> {
                prune(times, now);
                return times.isEmpty() ? null : times;
            }));
        }
    }

    /** 올림한 초. 아직 기다려야 하므로 1 이상이다. */
    private static long secondsUntil(Instant until, Instant now) {
        long millis = Duration.between(now, until).toMillis();
        return Math.max(1, (millis + 999) / 1000);
    }
}
