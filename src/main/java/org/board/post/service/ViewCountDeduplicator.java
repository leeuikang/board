package org.board.post.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * (글, 보는 사람)별로 마지막으로 센 시각을 메모리에 기록해, 기간(1시간) 안에 다시 보면 조회수를 올리지 않게 한다(docs/31).
 * 확인과 기록을 한 번에 해 같은 사람의 동시 요청도 하나만 통과한다. 재시작하면 초기화되고 서버가 여러 대면 공유되지 않는다(28과 같음).
 * <p>
 * 로그인 없이 볼 수 있으므로 기록 개수에 상한을 둔다(대략이다: 동시에 온 새 조합 수만큼 넘을 수 있다).
 * 가득 차면 처음 보는 조합은 기록하지 않고 센다(조회를 막지 않는 쪽을 택함). 정리는 28처럼 크기가 두 배가 될 때마다,
 * 가득 찬 동안에는 1분마다 한 번만, 한 스레드만 한다.
 */
@Service
public class ViewCountDeduplicator {

    private static final Logger log = LoggerFactory.getLogger(ViewCountDeduplicator.class);
    /** 기록이 이 개수를 넘으면 처음으로 정리한다. 이후에는 정리 뒤 크기의 두 배를 넘을 때 정리한다. */
    private static final int CLEANUP_THRESHOLD = 10_000;
    /** 가득 찬 동안 다시 정리하는 간격. 요청마다 전체를 훑지 않게 한다. */
    private static final Duration FULL_CLEANUP_INTERVAL = Duration.ofMinutes(1);

    private final ConcurrentHashMap<String, Instant> views = new ConcurrentHashMap<>();
    private final Duration window;
    private final int maxEntries;
    private final Clock clock;
    private final AtomicBoolean cleaning = new AtomicBoolean();
    private volatile int nextCleanupSize = CLEANUP_THRESHOLD;
    private volatile Instant nextFullCleanupAt = Instant.MIN;

    @Autowired
    public ViewCountDeduplicator(@Value("${board.view-count.dedupe-window:1h}") Duration window,
                                 @Value("${board.view-count.max-tracked-views:100000}") int maxEntries) {
        this(window, maxEntries, Clock.systemUTC());
    }

    ViewCountDeduplicator(Duration window, int maxEntries, Clock clock) {
        this.window = window;
        this.maxEntries = maxEntries;
        this.clock = clock;
    }

    /**
     * 조회수를 올려야 하면 기록한 시각을 돌려준다(롤백되면 {@link #release}로 되돌린다).
     * 기간 안에 이미 센 조회면 null이다. viewer는 "m:이메일" 또는 "ip:주소"처럼 회원과 IP가 겹치지 않는 값이다.
     */
    public Instant acquire(Long postId, String viewer) {
        Instant now = clock.instant();
        cleanUpIfNeeded(now);
        String key = postId + "|" + viewer;
        if (views.size() >= maxEntries && !views.containsKey(key)) {
            return now; // 가득 찼으면 기록하지 않고 센다(release는 아무 일도 하지 않는다)
        }
        boolean[] counted = {false};
        views.compute(key, (k, viewedAt) -> {
            if (viewedAt != null && now.isBefore(viewedAt.plus(window))) {
                return viewedAt;
            }
            counted[0] = true;
            return now;
        });
        return counted[0] ? now : null;
    }

    /** {@link #acquire}가 기록한 조회를 지운다. 글이 없거나 롤백돼 조회수가 오르지 않았을 때 부른다. */
    public void release(Long postId, String viewer, Instant acquiredAt) {
        views.remove(postId + "|" + viewer, acquiredAt);
    }

    private void cleanUpIfNeeded(Instant now) {
        if (!isCleanupDue(now) || !cleaning.compareAndSet(false, true)) {
            return; // 다른 스레드가 정리 중이면 기다리지 않는다
        }
        try {
            if (!isCleanupDue(now)) { // 맡기 직전에 다른 스레드가 끝냈을 수 있다
                return;
            }
            views.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().plus(window)));
            int remaining = views.size();
            nextCleanupSize = Math.max(CLEANUP_THRESHOLD, remaining * 2);
            nextFullCleanupAt = now.plus(FULL_CLEANUP_INTERVAL);
            if (remaining >= maxEntries) {
                log.warn("조회 기록이 상한({})에 닿아 새 조회는 중복 확인 없이 셉니다.", maxEntries);
            }
        } finally {
            cleaning.set(false);
        }
    }

    private boolean isCleanupDue(Instant now) {
        int size = views.size();
        return size > nextCleanupSize || (size >= maxEntries && !now.isBefore(nextFullCleanupAt));
    }

    /** 테스트용: 지금 기록하고 있는 (글, 사람) 수. */
    int trackedViews() {
        return views.size();
    }
}
