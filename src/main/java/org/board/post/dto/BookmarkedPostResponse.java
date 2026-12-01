package org.board.post.dto;

import org.board.board.dto.BoardResponse;
import org.board.post.domain.Bookmark;

import java.time.LocalDateTime;

/** 내 스크랩 목록의 한 줄: 글 요약(PostSummaryResponse와 같은 필드)과 스크랩한 시각. */
public record BookmarkedPostResponse(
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
        LocalDateTime bookmarkedAt
) {

    public static BookmarkedPostResponse from(Bookmark bookmark) {
        PostSummaryResponse post = PostSummaryResponse.from(bookmark.getPost());
        return new BookmarkedPostResponse(post.id(), post.board(), post.title(), post.author(), post.authorId(),
                post.likeCount(), post.commentCount(), post.viewCount(), post.createdAt(), post.updatedAt(),
                bookmark.getCreatedAt());
    }
}
