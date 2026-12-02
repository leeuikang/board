package org.board.member.service;

import org.board.global.exception.ErrorCode;
import org.board.global.exception.RateLimitException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 이메일별 재설정 메일 요청을 메모리에 센다(docs/28): 직전 요청에서 간격(1분)이 지나야 하고, 1시간에 한도(5번)까지.
 * 가입 여부를 드러내지 않도록 없는 이메일도 똑같이 센다. 확인과 기록을 한 번에 해 동시 요청도 한도까지만 통과한다.
 * 앱을 재시작하면 초기화되고 서버가 여러 대면 공유되지 않는다(09·20과 같음).
 * <p>
 * 로그인 없이 아무 이메일로나 부를 수 있으므로 기록 개수에 상한을 둔다. 상한은 대략이다: 확인과 기록이 따로라
 * 동시에 온 새 이메일 수만큼 넘을 수 있다. 가득 차면 처음 보는 이메일은 429다(메일 폭탄·발송 비용을 막는 쪽을 택함).
 * 정리는 크기가 두 배가 될 때마다, 가득 찬 동안에는 요청 간격마다 한 번만, 한 스레드만 해 요청마다 전체를 훑지 않는다.
 */
@Service
public class PasswordResetRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetRateLimiter.class);
    private static final Duration HOUR = Duration.ofHours(1);
    /** 기록이 이 개수를 넘으면 처음으로 정리한다. 이후에는 정리 뒤 크기의 두 배를 넘을 때 정리한다. */
    private static final int CLEANUP_THRESHOLD = 10_000;

    private final ConcurrentHashMap<String, Deque<Instant>> requests = new ConcurrentHashMap<>();
    private final Duration interval;
    private final int hourlyLimit;
    private final int maxEntries;
    private final Clock clock;
    /** 정리는 한 번에 한 스레드만 한다. 정리 중에 온 요청은 정리를 건너뛰고 그대로 판단한다(가득 차 있으면 처음 보는 이메일은 429). */
    private final AtomicBoolean cleaning = new AtomicBoolean();
    private volatile int nextCleanupSize = CLEANUP_THRESHOLD;
    private volatile Instant nextFullCleanupAt = Instant.MIN;

    @Autowired
    public PasswordResetRateLimiter(@Value("${board.password-reset.request-interval:1m}") Duration interval,
                                    @Value("${board.password-reset.hourly-limit:5}") int hourlyLimit,
                                    @Value("${board.password-reset.max-tracked-emails:100000}") int maxEntries) {
        this(interval, hourlyLimit, maxEntries, Clock.systemUTC());
    }

    PasswordResetRateLimiter(Duration interval, int hourlyLimit, int maxEntries, Clock clock) {
        this.interval = interval;
        this.hourlyLimit = hourlyLimit;
        this.maxEntries = maxEntries;
        this.clock = clock;
    }

    /**
     * 허용되면 이 요청을 기록하고 기록한 시각을 돌려준다(롤백되면 {@link #release}로 되돌린다).
     * 아니면 기록하지 않고 {@link RateLimitException}.
     */
    public Instant acquire(String email) {
        Instant now = clock.instant();
        cleanUpIfNeeded(now);
        if (requests.size() >= maxEntries && !requests.containsKey(email)) {
            throw new RateLimitException(ErrorCode.PASSWORD_RESET_RATE_LIMITED, secondsUntil(now.plus(interval), now));
        }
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
        return now;
    }

    /** {@link #acquire}가 기록한 요청을 지운다. 요청이 실패(롤백)해 메일이 나가지 않았을 때 부른다. */
    public void release(String email, Instant acquiredAt) {
        requests.computeIfPresent(email, (key, times) -> {
            times.removeLastOccurrence(acquiredAt);
            return times.isEmpty() ? null : times;
        });
    }

    private static void prune(Deque<Instant> times, Instant now) {
        while (!times.isEmpty() && !now.isBefore(times.peekFirst().plus(HOUR))) {
            times.pollFirst();
        }
    }

    private void cleanUpIfNeeded(Instant now) {
        if (!isCleanupDue(now) || !cleaning.compareAndSet(false, true)) {
            return; // 다른 스레드가 정리 중이면 기다리지 않는다. 가득 차 있으면 (그 정리가 자리를 비우기 전이라도) 429다
        }
        try {
            if (!isCleanupDue(now)) { // 맡기 직전에 다른 스레드가 끝냈을 수 있다
                return;
            }
            requests.keySet().forEach(key -> requests.computeIfPresent(key, (k, times) -> {
                prune(times, now);
                return times.isEmpty() ? null : times;
            }));
            int remaining = requests.size();
            nextCleanupSize = Math.max(CLEANUP_THRESHOLD, remaining * 2);
            nextFullCleanupAt = now.plus(interval);
            if (remaining >= maxEntries) { // 정리는 한 스레드만 하므로 가득 찬 동안 간격마다 한 줄만 남는다
                log.warn("비밀번호 재설정 요청 기록이 상한({})에 닿아 새 이메일의 요청을 막고 있습니다.", maxEntries);
            }
        } finally {
            cleaning.set(false);
        }
    }

    private boolean isCleanupDue(Instant now) {
        int size = requests.size();
        return size > nextCleanupSize || (size >= maxEntries && !now.isBefore(nextFullCleanupAt));
    }

    /** 테스트용: 지금 기록하고 있는 이메일 수. */
    int trackedEmails() {
        return requests.size();
    }

    /** 올림한 초. 아직 기다려야 하므로 1 이상이다. */
    private static long secondsUntil(Instant until, Instant now) {
        long millis = Duration.between(now, until).toMillis();
        return Math.max(1, (millis + 999) / 1000);
    }
}
