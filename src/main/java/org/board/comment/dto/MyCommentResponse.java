package org.board.comment.dto;

import org.board.comment.domain.Comment;

import java.time.LocalDateTime;

public record MyCommentResponse(
        Long id,
        Long postId,
        Long parentId,
        String postTitle,
        String content,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static MyCommentResponse from(Comment comment) {
        return new MyCommentResponse(
                comment.getId(),
                comment.getPost().getId(),
                comment.getParent() == null ? null : comment.getParent().getId(),
                comment.getPost().getTitle(),
                comment.getContent(),
                comment.getCreatedAt(),
                comment.getUpdatedAt()
        );
    }
}
