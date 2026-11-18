package org.board.member.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 이메일별 연속 로그인 실패를 메모리에 세고, 기준 횟수에 닿으면 일정 시간 로그인을 막는다.
 * 앱을 재시작하면 초기화되고 서버가 여러 대면 공유되지 않는다(H2와 같은 학습용 전제).
 */
@Service
public class LoginAttemptService {

    /** 이 개수를 넘으면 만료된 항목을 정리한다. 없는 이메일로 계속 시도해도 메모리가 무한히 늘지 않게 한다. */
    private static final int CLEANUP_THRESHOLD = 10_000;

    private record Attempt(int failures, Instant resetAt) {
    }

    private final ConcurrentHashMap<String, Attempt> attempts = new ConcurrentHashMap<>();
    private final int maxFailures;
    private final Duration lockDuration;
    private final Clock clock;

    @Autowired
    public LoginAttemptService(@Value("${board.login.max-failures:3}") int maxFailures,
                               @Value("${board.login.lock-duration:5m}") Duration lockDuration) {
        this(maxFailures, lockDuration, Clock.systemUTC());
    }

    LoginAttemptService(int maxFailures, Duration lockDuration, Clock clock) {
        this.maxFailures = maxFailures;
        this.lockDuration = lockDuration;
        this.clock = clock;
    }

    public boolean isLocked(String email) {
        Attempt attempt = attempts.get(email);
        return attempt != null && attempt.failures() >= maxFailures && clock.instant().isBefore(attempt.resetAt());
    }

    /** 잠금 중에는 호출되지 않는다(잠금 시간이 연장되지 않는다). 마지막 실패로부터 잠금 시간이 지나면 횟수는 처음부터 센다. */
    public void recordFailure(String email) {
        Instant now = clock.instant();
        if (attempts.size() > CLEANUP_THRESHOLD) {
            attempts.values().removeIf(a -> !now.isBefore(a.resetAt()));
        }
        attempts.compute(email, (key, attempt) -> {
            int failures = (attempt == null || !now.isBefore(attempt.resetAt())) ? 1 : attempt.failures() + 1;
            return new Attempt(failures, now.plus(lockDuration));
        });
    }

    public void reset(String email) {
        attempts.remove(email);
    }
}
