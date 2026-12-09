package org.board.post.dto;

import org.board.board.dto.BoardResponse;
import org.board.post.domain.Post;

import java.time.LocalDateTime;

/**
 * 목록용. 본문은 상세 조회(PostResponse)에서만 돌려준다. hidden은 신고로 숨겨졌는지(docs/33)이고,
 * 숨긴 글은 내 글 목록에만 나온다.
 */
public record PostSummaryResponse(
        Long id,
        BoardResponse board,
        String title,
        String author,
        Long authorId,
        long likeCount,
        long commentCount,
        long viewCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        boolean hidden
) {

    public static PostSummaryResponse from(Post post) {
        return new PostSummaryResponse(
                post.getId(),
                BoardResponse.from(post.getBoard()),
                post.getTitle(),
                post.getMember().getNickname(),
                post.getMember().getIdUnlessWithdrawn(),
                post.getLikeCount(),
                post.getCommentCount(),
                post.getViewCount(),
                post.getCreatedAt(),
                post.getUpdatedAt(),
                post.isHidden()
        );
    }
}
