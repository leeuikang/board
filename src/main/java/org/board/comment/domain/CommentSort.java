package org.board.comment.domain;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;

/** 댓글 목록 정렬(docs/48). 최상위 댓글에만 쓰고, 답글은 늘 오래된 순이다. */
public enum CommentSort {
    OLDEST("oldest"),
    /** 삭제 표시된 댓글은 맨 뒤, 그 밖에는 좋아요 수 순이고 같으면 최신 댓글 먼저. */
    LIKES("likes");

    private final String value;

    CommentSort(String value) {
        this.value = value;
    }

    public static CommentSort from(String value) {
        for (CommentSort candidate : values()) {
            if (candidate.value.equals(value)) {
                return candidate;
            }
        }
        throw new BusinessException(ErrorCode.INVALID_COMMENT_SORT);
    }
}
