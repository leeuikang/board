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
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 회원별 인증 메일 발송을 메모리에 센다(docs/29): 직전 발송에서 간격(1분)이 지나야 하고, 1시간에 한도(5번)까지.
 * 가입할 때 보낸 메일도 첫 발송으로 센다. 기록은 회원마다 하나라 28과 달리 상한은 두지 않는다. 다만 가입은 로그인 없이
 * 할 수 있어 기록이 많아질 수 있으므로, 정리는 크기가 두 배가 될 때마다 한 스레드만 한다(28과 같음). 요청마다 전체를 훑지 않는다.
 * 앱을 재시작하면 초기화되고 서버가 여러 대면 공유되지 않는다(09·20·28과 같음).
 */
@Service
public class EmailVerificationRateLimiter {

    private static final Duration HOUR = Duration.ofHours(1);
    /** 기록이 이 개수를 넘으면 처음으로 정리한다. 이후에는 정리 뒤 크기의 두 배를 넘을 때 정리한다(28과 같음). */
    private static final int CLEANUP_THRESHOLD = 10_000;

    private final ConcurrentHashMap<Long, Deque<Instant>> requests = new ConcurrentHashMap<>();
    private final Duration interval;
    private final int hourlyLimit;
    private final Clock clock;
    private final AtomicBoolean cleaning = new AtomicBoolean();
    private volatile int nextCleanupSize = CLEANUP_THRESHOLD;

    @Autowired
    public EmailVerificationRateLimiter(@Value("${board.email-verification.request-interval:1m}") Duration interval,
                                        @Value("${board.email-verification.hourly-limit:5}") int hourlyLimit) {
        this(interval, hourlyLimit, Clock.systemUTC());
    }

    EmailVerificationRateLimiter(Duration interval, int hourlyLimit, Clock clock) {
        this.interval = interval;
        this.hourlyLimit = hourlyLimit;
        this.clock = clock;
    }

    /**
     * 허용되면 이 발송을 기록하고 기록한 시각을 돌려준다(롤백되면 {@link #release}로 되돌린다).
     * 아니면 기록하지 않고 {@link RateLimitException}.
     */
    public Instant acquire(Long memberId) {
        Instant now = clock.instant();
        cleanUpIfLarge(now);
        long[] retryAfter = {0};
        requests.compute(memberId, (key, times) -> {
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
            throw new RateLimitException(ErrorCode.EMAIL_VERIFICATION_RATE_LIMITED, retryAfter[0]);
        }
        return now;
    }

    /** {@link #acquire}가 기록한 발송을 지운다. 요청이 실패(롤백)해 메일이 나가지 않았을 때 부른다. */
    public void release(Long memberId, Instant acquiredAt) {
        requests.computeIfPresent(memberId, (key, times) -> {
            times.removeLastOccurrence(acquiredAt);
            return times.isEmpty() ? null : times;
        });
    }

    private static void prune(Deque<Instant> times, Instant now) {
        while (!times.isEmpty() && !now.isBefore(times.peekFirst().plus(HOUR))) {
            times.pollFirst();
        }
    }

    private void cleanUpIfLarge(Instant now) {
        if (requests.size() <= nextCleanupSize || !cleaning.compareAndSet(false, true)) {
            return; // 다른 스레드가 정리 중이면 기다리지 않는다
        }
        try {
            requests.keySet().forEach(key -> requests.computeIfPresent(key, (k, times) -> {
                prune(times, now);
                return times.isEmpty() ? null : times;
            }));
            nextCleanupSize = Math.max(CLEANUP_THRESHOLD, requests.size() * 2);
        } finally {
            cleaning.set(false);
        }
    }

    /** 테스트용: 지금 기록하고 있는 회원 수. */
    int trackedMembers() {
        return requests.size();
    }

    /** 올림한 초. 아직 기다려야 하므로 1 이상이다. */
    private static long secondsUntil(Instant until, Instant now) {
        long millis = Duration.between(now, until).toMillis();
        return Math.max(1, (millis + 999) / 1000);
    }
}
