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
        cleanUpIfLarge(now);
        attempts.compute(email, (key, attempt) -> nextFailure(attempt, now));
    }

    /**
     * 비밀번호를 비교하기 전에 부른다. 막혀 있으면 false를 돌려주고 아무것도 바꾸지 않는다(잠금 시간이 연장되지 않는다).
     * 아니면 이 시도를 실패로 미리 세고 true를 돌려준다. 성공하면 호출한 쪽이 {@link #reset}으로 지운다.
     * 확인과 기록을 한 번에 하므로 동시에 들어온 요청도 기준 횟수까지만 비밀번호 비교로 넘어간다.
     */
    public boolean tryAcquire(String email) {
        Instant now = clock.instant();
        cleanUpIfLarge(now);
        boolean[] acquired = {false};
        attempts.compute(email, (key, attempt) -> {
            if (attempt != null && attempt.failures() >= maxFailures && now.isBefore(attempt.resetAt())) {
                return attempt;
            }
            acquired[0] = true;
            return nextFailure(attempt, now);
        });
        return acquired[0];
    }

    private Attempt nextFailure(Attempt attempt, Instant now) {
        int failures = (attempt == null || !now.isBefore(attempt.resetAt())) ? 1 : attempt.failures() + 1;
        return new Attempt(failures, now.plus(lockDuration));
    }

    private void cleanUpIfLarge(Instant now) {
        if (attempts.size() > CLEANUP_THRESHOLD) {
            attempts.values().removeIf(a -> !now.isBefore(a.resetAt()));
        }
    }

    public void reset(String email) {
        attempts.remove(email);
    }
}
