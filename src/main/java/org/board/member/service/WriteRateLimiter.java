package org.board.member.service;

import org.board.global.exception.ErrorCode;
import org.board.global.exception.RateLimitException;
import org.board.member.domain.Member;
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
 * 회원별 글·댓글 작성 수, 글 수정 수(docs/36), 파일 올리기 수(docs/42), 쪽지 보내기 수(docs/55)를 메모리에 세고, 기준 시간(슬라이딩 윈도) 안에 한도만큼 썼으면 429로 막는다(docs/20).
 * 성공한 작성만 센다. 호출하는 쪽은 회원 행을 잠근 채로 {@link #checkAllowed} → 저장 → {@link #record} 순서로 부르므로
 * 같은 회원의 동시 요청도 차례로 처리되어 한도를 넘지 않는다. 관리자는 제한하지 않는다.
 * 앱을 재시작하면 초기화되고 서버가 여러 대면 공유되지 않는다(09의 LoginAttemptService와 같음).
 */
@Service
public class WriteRateLimiter {

    public enum Target { POST, COMMENT, POST_EDIT, ATTACHMENT, MESSAGE }

    /** 이 개수를 넘으면 기준 시간이 지난 기록을 정리한다. */
    private static final int CLEANUP_THRESHOLD = 10_000;

    private record Key(Target target, Long memberId) {
    }

    private final ConcurrentHashMap<Key, Deque<Instant>> writes = new ConcurrentHashMap<>();
    private final int postLimit;
    private final int commentLimit;
    private final int postEditLimit;
    private final int attachmentLimit;
    private final int messageLimit;
    private final Duration window;
    private final Clock clock;

    @Autowired
    public WriteRateLimiter(@Value("${board.write-limit.post:3}") int postLimit,
                            @Value("${board.write-limit.comment:10}") int commentLimit,
                            @Value("${board.write-limit.post-edit:5}") int postEditLimit,
                            @Value("${board.write-limit.attachment:10}") int attachmentLimit,
                            @Value("${board.write-limit.message:5}") int messageLimit,
                            @Value("${board.write-limit.window:1m}") Duration window) {
        this(postLimit, commentLimit, postEditLimit, attachmentLimit, messageLimit, window, Clock.systemUTC());
    }

    WriteRateLimiter(int postLimit, int commentLimit, int postEditLimit, int attachmentLimit, int messageLimit,
                     Duration window, Clock clock) {
        this.postLimit = postLimit;
        this.commentLimit = commentLimit;
        this.postEditLimit = postEditLimit;
        this.attachmentLimit = attachmentLimit;
        this.messageLimit = messageLimit;
        this.window = window;
        this.clock = clock;
    }

    /** 한도에 닿았으면 {@link RateLimitException}. 기록은 남기지 않는다. */
    public void checkAllowed(Target target, Member member) {
        if (member.isAdmin()) {
            return;
        }
        Instant now = clock.instant();
        long[] retryAfter = {0};
        writes.computeIfPresent(new Key(target, member.getId()), (key, times) -> {
            prune(times, now);
            if (times.size() >= limit(target)) {
                retryAfter[0] = secondsUntil(times.peekFirst().plus(window), now);
            }
            return times.isEmpty() ? null : times;
        });
        if (retryAfter[0] > 0) {
            throw new RateLimitException(errorCode(target), retryAfter[0]);
        }
    }

    /** 작성이 성공한 뒤, 회원 행 잠금을 풀기(커밋) 전에 부른다. */
    public void record(Target target, Member member) {
        if (member.isAdmin()) {
            return;
        }
        Instant now = clock.instant();
        cleanUpIfLarge(now);
        writes.compute(new Key(target, member.getId()), (key, times) -> {
            Deque<Instant> recent = (times == null) ? new ArrayDeque<>() : times;
            prune(recent, now);
            recent.addLast(now);
            return recent;
        });
    }

    private void prune(Deque<Instant> times, Instant now) {
        while (!times.isEmpty() && !now.isBefore(times.peekFirst().plus(window))) {
            times.pollFirst();
        }
    }

    private void cleanUpIfLarge(Instant now) {
        if (writes.size() > CLEANUP_THRESHOLD) {
            writes.keySet().forEach(key -> writes.computeIfPresent(key, (k, times) -> {
                prune(times, now);
                return times.isEmpty() ? null : times;
            }));
        }
    }

    private int limit(Target target) {
        return switch (target) {
            case POST -> postLimit;
            case COMMENT -> commentLimit;
            case POST_EDIT -> postEditLimit;
            case ATTACHMENT -> attachmentLimit;
            case MESSAGE -> messageLimit;
        };
    }

    private static ErrorCode errorCode(Target target) {
        return switch (target) {
            case POST -> ErrorCode.POST_RATE_LIMITED;
            case COMMENT -> ErrorCode.COMMENT_RATE_LIMITED;
            case POST_EDIT -> ErrorCode.POST_EDIT_RATE_LIMITED;
            case ATTACHMENT -> ErrorCode.ATTACHMENT_RATE_LIMITED;
            case MESSAGE -> ErrorCode.MESSAGE_RATE_LIMITED;
        };
    }

    /** 올림한 초. 가장 오래된 기록이 아직 기준 시간 안이므로 1 이상이다. */
    private static long secondsUntil(Instant until, Instant now) {
        long millis = Duration.between(now, until).toMillis();
        return Math.max(1, (millis + 999) / 1000);
    }
}
