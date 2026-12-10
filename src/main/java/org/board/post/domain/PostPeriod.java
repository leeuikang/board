package org.board.post.domain;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;

import java.time.Duration;
import java.time.LocalDateTime;

/** 인기 글의 기간(docs/34). 이 기간 안에 작성된 글만 센다. */
public enum PostPeriod {
    DAY("day", Duration.ofDays(1)),
    WEEK("week", Duration.ofDays(7)),
    MONTH("month", Duration.ofDays(30));

    private final String value;
    private final Duration duration;

    PostPeriod(String value, Duration duration) {
        this.value = value;
        this.duration = duration;
    }

    public LocalDateTime since(LocalDateTime now) {
        return now.minus(duration);
    }

    public static PostPeriod from(String value) {
        for (PostPeriod candidate : values()) {
            if (candidate.value.equals(value)) {
                return candidate;
            }
        }
        throw new BusinessException(ErrorCode.INVALID_PERIOD);
    }
}
