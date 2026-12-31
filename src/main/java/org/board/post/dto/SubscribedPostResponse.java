package org.board.post.dto;

import org.board.board.dto.BoardResponse;
import org.board.post.domain.PostSubscription;

import java.time.LocalDateTime;
import java.util.List;

/** 내 구독 목록의 한 줄(docs/61): 글 요약(PostSummaryResponse와 같은 필드)과 구독한 시각. 숨긴 글은 나오지 않아 hidden은 담지 않는다. */
public record SubscribedPostResponse(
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
        LocalDateTime subscribedAt,
        boolean liked,
        boolean bookmarked,
        List<String> tags
) {

    public static SubscribedPostResponse from(PostSubscription subscription, boolean liked, boolean bookmarked,
                                              List<String> tags) {
        PostSummaryResponse post = PostSummaryResponse.from(subscription.getPost(), liked, bookmarked, tags);
        return new SubscribedPostResponse(post.id(), post.board(), post.title(), post.author(), post.authorId(),
                post.authorImageUrl(),
                post.likeCount(), post.commentCount(), post.viewCount(), post.createdAt(), post.updatedAt(),
                post.editedAt(), subscription.getCreatedAt(), post.liked(), post.bookmarked(), post.tags());
    }
}
