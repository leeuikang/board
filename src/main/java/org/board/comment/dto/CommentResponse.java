package org.board.comment.dto;

import org.board.comment.domain.Comment;

import java.time.LocalDateTime;

public record CommentResponse(
        Long id,
        Long postId,
        Long parentId,
        String content,
        String author,
        Long authorId,
        boolean deleted,
        boolean blocked,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    static final String DELETED_CONTENT = "삭제된 댓글입니다.";
    static final String BLOCKED_CONTENT = "차단한 회원의 댓글입니다.";

    /** 작성·수정 응답처럼 차단과 무관한 자리. */
    public static CommentResponse from(Comment comment) {
        return from(comment, false);
    }

    /**
     * 삭제 표시된 댓글은 내용과 작성자(authorId 포함)를 비운다. 탈퇴한 작성자의 authorId도 null이다(docs/27).
     * 로그인한 내가 작성자를 차단했으면(authorBlocked) 같은 방식으로 가린다(docs/30). 삭제 표시가 먼저다.
     */
    public static CommentResponse from(Comment comment, boolean authorBlocked) {
        boolean deleted = comment.isDeleted();
        boolean blocked = !deleted && authorBlocked;
        boolean hidden = deleted || blocked;
        return new CommentResponse(
                comment.getId(),
                comment.getPost().getId(),
                comment.getParent() == null ? null : comment.getParent().getId(),
                deleted ? DELETED_CONTENT : blocked ? BLOCKED_CONTENT : comment.getContent(),
                hidden ? null : comment.getMember().getNickname(),
                hidden ? null : comment.getMember().getIdUnlessWithdrawn(),
                deleted,
                blocked,
                comment.getCreatedAt(),
                comment.getUpdatedAt()
        );
    }
}
