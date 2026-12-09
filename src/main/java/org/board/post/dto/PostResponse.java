package org.board.post.dto;

import org.board.board.dto.BoardResponse;
import org.board.post.domain.Post;

import java.time.LocalDateTime;

/** hidden은 신고로 숨겨졌는지(docs/33). 작성자 본인·관리자가 아니면 제목·본문을 가린다. */
public record PostResponse(
        Long id,
        BoardResponse board,
        String title,
        String content,
        String author,
        Long authorId,
        long likeCount,
        long commentCount,
        long viewCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        boolean hidden
) {

    public static final String HIDDEN_CONTENT = "신고로 숨겨진 글입니다.";

    /** 작성·수정 응답처럼 작성자 본인이 받는 자리. 숨겨졌어도 그대로 보인다. */
    public static PostResponse from(Post post) {
        return from(post, false);
    }

    /** mask면 신고로 숨긴 글의 제목·본문을 가린다(docs/33). 숨기지 않은 글이면 무시한다. */
    public static PostResponse from(Post post, boolean mask) {
        boolean hide = mask && post.isHidden();
        return new PostResponse(
                post.getId(),
                BoardResponse.from(post.getBoard()),
                hide ? HIDDEN_CONTENT : post.getTitle(),
                hide ? HIDDEN_CONTENT : post.getContent(),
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
