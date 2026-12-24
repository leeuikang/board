package org.board.comment.dto;

import org.board.comment.domain.Comment;

import java.time.LocalDateTime;
import java.util.List;

/** 댓글 목록의 최상위 댓글. 답글은 처음 몇 개만 담고, 나머지는 /api/comments/{id}/replies로 받는다. */
public record CommentThreadResponse(
        Long id,
        Long postId,
        Long parentId,
        String content,
        String author,
        Long authorId,
        String authorImageUrl,
        boolean deleted,
        boolean hidden,
        boolean blocked,
        long likeCount,
        boolean liked,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime editedAt,
        long replyCount,
        List<CommentResponse> replies
) {

    public static CommentThreadResponse from(Comment comment, boolean authorBlocked, boolean canSeeHidden,
                                             boolean liked, long replyCount, List<CommentResponse> replies) {
        CommentResponse base = CommentResponse.from(comment, authorBlocked, canSeeHidden, liked);
        return new CommentThreadResponse(base.id(), base.postId(), base.parentId(), base.content(), base.author(),
                base.authorId(), base.authorImageUrl(), base.deleted(), base.hidden(), base.blocked(),
                base.likeCount(), base.liked(), base.createdAt(), base.updatedAt(), base.editedAt(),
                replyCount, replies);
    }
}
