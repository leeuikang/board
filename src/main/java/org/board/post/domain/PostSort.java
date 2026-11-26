package org.board.post.domain;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.springframework.data.domain.Sort;

/** 글 목록 정렬. 값이 같으면 최신 글(id 큰 순)을 먼저 보여 페이지를 넘길 때 겹치거나 빠지지 않게 한다(docs/14). */
public enum PostSort {
    LATEST("latest", Sort.by(Sort.Direction.DESC, "id")),
    LIKES("likes", Sort.by(Sort.Direction.DESC, "likeCount", "id")),
    COMMENTS("comments", Sort.by(Sort.Direction.DESC, "commentCount", "id")),
    VIEWS("views", Sort.by(Sort.Direction.DESC, "viewCount", "id"));

    private final String value;
    private final Sort sort;

    PostSort(String value, Sort sort) {
        this.value = value;
        this.sort = sort;
    }

    public Sort toSort() {
        return sort;
    }

    public static PostSort from(String value) {
        for (PostSort candidate : values()) {
            if (candidate.value.equals(value)) {
                return candidate;
            }
        }
        throw new BusinessException(ErrorCode.INVALID_SORT);
    }
}
