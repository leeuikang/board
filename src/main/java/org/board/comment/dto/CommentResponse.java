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
        String authorImageUrl,
        boolean deleted,
        boolean hidden,
        boolean blocked,
        long likeCount,
        boolean liked,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime editedAt
) {

    static final String DELETED_CONTENT = "삭제된 댓글입니다.";
    static final String HIDDEN_CONTENT = "신고로 숨겨진 댓글입니다.";
    static final String BLOCKED_CONTENT = "차단한 회원의 댓글입니다.";

    /**
     * 작성·수정 응답처럼 작성자 본인이 받는 자리. 차단과 무관하고, 신고로 숨겨졌어도 그대로 보인다.
     * liked는 내가 좋아요를 눌렀는지(docs/44): 작성 응답은 false, 수정 응답은 읽은 값.
     */
    public static CommentResponse from(Comment comment, boolean liked) {
        return from(comment, false, true, liked);
    }

    /**
     * 삭제 표시된 댓글은 내용과 작성자(authorId 포함)를 비운다. 탈퇴한 작성자의 authorId도 null이다(docs/27).
     * 신고로 숨긴 댓글은 hidden이고, 작성자 본인·관리자가 아니면(canSeeHidden이 아니면) 같은 방식으로 가린다(docs/33).
     * 로그인한 내가 작성자를 차단했으면(authorBlocked) 같은 방식으로 가린다(docs/30). 삭제 표시 → 숨김 → 차단 순이다.
     * liked는 로그인한 내가 좋아요를 눌렀는지이고(로그인하지 않았으면 false), 가려진 댓글도 그대로 보여 준다(docs/44).
     */
    public static CommentResponse from(Comment comment, boolean authorBlocked, boolean canSeeHidden,
                                       boolean liked) {
        boolean deleted = comment.isDeleted();
        boolean hidden = !deleted && comment.isHidden();
        boolean maskedHidden = hidden && !canSeeHidden;
        boolean blocked = !deleted && !maskedHidden && authorBlocked;
        boolean masked = deleted || maskedHidden || blocked;
        return new CommentResponse(
                comment.getId(),
                comment.getPost().getId(),
                comment.getParent() == null ? null : comment.getParent().getId(),
                deleted ? DELETED_CONTENT : maskedHidden ? HIDDEN_CONTENT : blocked ? BLOCKED_CONTENT
                        : comment.getContent(),
                masked ? null : comment.getMember().getNickname(),
                masked ? null : comment.getMember().getIdUnlessWithdrawn(),
                masked ? null : comment.getMember().getProfileImageUrl(), // 탈퇴한 회원은 이미지가 없다(docs/53)
                deleted,
                hidden,
                blocked,
                comment.getLikeCount(), // 가려진 댓글도 그대로 보여 준다(docs/37)
                liked,
                comment.getCreatedAt(),
                comment.getUpdatedAt(),
                comment.getEditedAt()
        );
    }
}
