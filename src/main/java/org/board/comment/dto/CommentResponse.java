package org.board.comment.dto;

import org.board.comment.domain.Comment;

import java.time.LocalDateTime;

public record CommentResponse(
        Long id,
        Long postId,
        Long parentId,
        String content,
        String author,
        boolean deleted,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    static final String DELETED_CONTENT = "삭제된 댓글입니다.";

    /** 삭제 표시된 댓글은 내용과 작성자를 비운다. */
    public static CommentResponse from(Comment comment) {
        boolean deleted = comment.isDeleted();
        return new CommentResponse(
                comment.getId(),
                comment.getPost().getId(),
                comment.getParent() == null ? null : comment.getParent().getId(),
                deleted ? DELETED_CONTENT : comment.getContent(),
                deleted ? null : comment.getMember().getNickname(),
                deleted,
                comment.getCreatedAt(),
                comment.getUpdatedAt()
        );
    }
}
