package org.board.post.dto;

import org.board.board.dto.BoardResponse;
import org.board.post.domain.Post;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 목록용. 본문은 상세 조회(PostResponse)에서만 돌려준다. hidden은 신고로 숨겨졌는지(docs/33)이고,
 * 숨긴 글은 내 글 목록에만 나온다. liked·bookmarked는 로그인한 내가 좋아요를 눌렀는지·스크랩했는지이고 로그인하지 않았으면 false(docs/46·50).
 * editedAt은 제목·본문을 마지막으로 고친 시각(docs/49), 고친 적 없으면 null.
 * tags는 붙인 순이고 없으면 빈 배열이다(docs/59).
 */
public record PostSummaryResponse(
        Long id,
        BoardResponse board,
        String title,
        String author,
        Long authorId,
        String authorImageUrl,
        long likeCount,
        long commentCount,
        long viewCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime editedAt,
        boolean hidden,
        boolean liked,
        boolean bookmarked,
        List<String> tags
) {

    public static PostSummaryResponse from(Post post, boolean liked, boolean bookmarked, List<String> tags) {
        return new PostSummaryResponse(
                post.getId(),
                BoardResponse.from(post.getBoard()),
                post.getTitle(),
                post.getMember().getNickname(),
                post.getMember().getIdUnlessWithdrawn(),
                post.getMember().getProfileImageUrl(),
                post.getLikeCount(),
                post.getCommentCount(),
                post.getViewCount(),
                post.getCreatedAt(),
                post.getUpdatedAt(),
                post.getEditedAt(),
                post.isHidden(),
                liked,
                bookmarked,
                tags
        );
    }
}
