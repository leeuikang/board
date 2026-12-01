package org.board.post.dto;

import org.board.board.dto.BoardResponse;
import org.board.post.domain.Post;

import java.time.LocalDateTime;

public record PostResponse(
        Long id,
        BoardResponse board,
        String title,
        String content,
        String author,
        Long authorId,
        long likeCount,
        long commentCount,
        long viewCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static PostResponse from(Post post) {
        return new PostResponse(
                post.getId(),
                BoardResponse.from(post.getBoard()),
                post.getTitle(),
                post.getContent(),
                post.getMember().getNickname(),
                post.getMember().getIdUnlessWithdrawn(),
                post.getLikeCount(),
                post.getCommentCount(),
                post.getViewCount(),
                post.getCreatedAt(),
                post.getUpdatedAt()
        );
    }
}
