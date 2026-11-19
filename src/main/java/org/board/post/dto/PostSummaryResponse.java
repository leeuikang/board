package org.board.post.dto;

import org.board.post.domain.Post;

import java.time.LocalDateTime;

/** 목록용. 본문은 상세 조회(PostResponse)에서만 돌려준다. */
public record PostSummaryResponse(
        Long id,
        String title,
        String author,
        long likeCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static PostSummaryResponse from(Post post, long likeCount) {
        return new PostSummaryResponse(
                post.getId(),
                post.getTitle(),
                post.getMember().getNickname(),
                likeCount,
                post.getCreatedAt(),
                post.getUpdatedAt()
        );
    }
}
