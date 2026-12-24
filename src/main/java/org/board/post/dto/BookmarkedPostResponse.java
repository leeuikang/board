package org.board.post.dto;

import org.board.board.dto.BoardResponse;
import org.board.post.domain.Bookmark;

import java.time.LocalDateTime;

/**
 * 내 스크랩 목록의 한 줄: 글 요약(PostSummaryResponse와 같은 필드)과 스크랩한 시각, 내가 좋아요를 눌렀는지(docs/46).
 * 스크랩 목록이라 내가 스크랩했는지는 늘 true여서 담지 않는다.
 */
public record BookmarkedPostResponse(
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
        LocalDateTime bookmarkedAt,
        boolean liked
) {

    public static BookmarkedPostResponse from(Bookmark bookmark, boolean liked) {
        PostSummaryResponse post = PostSummaryResponse.from(bookmark.getPost(), liked, true);
        return new BookmarkedPostResponse(post.id(), post.board(), post.title(), post.author(), post.authorId(),
                post.authorImageUrl(),
                post.likeCount(), post.commentCount(), post.viewCount(), post.createdAt(), post.updatedAt(),
                post.editedAt(), bookmark.getCreatedAt(), post.liked());
    }
}
