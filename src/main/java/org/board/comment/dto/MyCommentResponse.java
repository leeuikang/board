package org.board.comment.dto;

import org.board.comment.domain.Comment;
import org.board.post.domain.Post;
import org.board.post.dto.PostResponse;

import java.time.LocalDateTime;

/**
 * hidden은 신고로 숨겨졌는지(docs/33). 내 댓글이라 숨겨졌어도 내용을 그대로 보여준다.
 * 댓글을 단 글이 신고로 숨겨졌고 내 글이 아니면 글 제목은 상세처럼 가린다.
 */
public record MyCommentResponse(
        Long id,
        Long postId,
        Long parentId,
        String postTitle,
        String content,
        boolean hidden,
        long likeCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime editedAt
) {

    public static MyCommentResponse from(Comment comment) {
        Post post = comment.getPost();
        // 회원 id는 프록시에서 읽어 글 작성자를 따로 조회하지 않는다
        boolean maskTitle = post.isHidden() && !post.getMember().getId().equals(comment.getMember().getId());
        return new MyCommentResponse(
                comment.getId(),
                post.getId(),
                comment.getParent() == null ? null : comment.getParent().getId(),
                maskTitle ? PostResponse.HIDDEN_CONTENT : post.getTitle(),
                comment.getContent(),
                comment.isHidden(),
                comment.getLikeCount(),
                comment.getCreatedAt(),
                comment.getUpdatedAt(),
                comment.getEditedAt()
        );
    }
}
