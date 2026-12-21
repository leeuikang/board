package org.board.post.dto;

import org.board.board.dto.BoardResponse;
import org.board.post.domain.Post;

import java.time.LocalDateTime;

/**
 * 목록용. 본문은 상세 조회(PostResponse)에서만 돌려준다. hidden은 신고로 숨겨졌는지(docs/33)이고,
 * 숨긴 글은 내 글 목록에만 나온다. liked는 로그인한 내가 좋아요를 눌렀는지이고 로그인하지 않았으면 false(docs/46).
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
        boolean hidden,
        boolean liked
) {

    public static PostSummaryResponse from(Post post, boolean liked) {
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
                post.isHidden(),
                liked
        );
    }
}
