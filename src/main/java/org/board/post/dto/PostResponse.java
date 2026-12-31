package org.board.post.dto;

import org.board.attachment.dto.AttachmentResponse;
import org.board.board.dto.BoardResponse;
import org.board.poll.dto.PollResponse;
import org.board.post.domain.Post;

import java.time.LocalDateTime;
import java.util.List;

/**
 * hidden은 신고로 숨겨졌는지(docs/33). 작성자 본인·관리자가 아니면 제목·본문을 가리고 첨부(docs/42)·태그(docs/59)도 비운다.
 * liked·bookmarked는 로그인한 내가 좋아요·스크랩했는지이고, 로그인하지 않았으면 false다(docs/44).
 * subscribed는 로그인한 내가 구독했는지이고 상세에만 있다(docs/61).
 * editedAt은 제목·본문을 마지막으로 고친 시각이고 고친 적 없으면 null이다. 숨긴 글도 그대로 보여 준다(docs/49).
 * tags는 붙인 순(docs/59), attachments는 올린 순. poll은 투표가 없으면 null이고, 숨긴 글을 가릴 때도 null이다(docs/54).
 */
public record PostResponse(
        Long id,
        BoardResponse board,
        String title,
        String content,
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
        boolean subscribed,
        List<String> tags,
        List<AttachmentResponse> attachments,
        PollResponse poll
) {

    public static final String HIDDEN_CONTENT = "신고로 숨겨진 글입니다.";

    /** 글 작성 응답. 새 글이라 좋아요·스크랩·구독이 없다. */
    public static PostResponse from(Post post, List<String> tags, List<AttachmentResponse> attachments,
                                    PollResponse poll) {
        return from(post, false, false, false, false, tags, attachments, poll);
    }

    /**
     * mask면 신고로 숨긴 글의 제목·본문·첨부·투표·태그를 가린다(docs/33). 숨기지 않은 글이면 무시한다.
     * 가려도 liked·bookmarked·subscribed는 그대로 보여 준다(docs/44·61).
     */
    public static PostResponse from(Post post, boolean mask, boolean liked, boolean bookmarked, boolean subscribed,
                                    List<String> tags, List<AttachmentResponse> attachments, PollResponse poll) {
        boolean hide = mask && post.isHidden();
        return new PostResponse(
                post.getId(),
                BoardResponse.from(post.getBoard()),
                hide ? HIDDEN_CONTENT : post.getTitle(),
                hide ? HIDDEN_CONTENT : post.getContent(),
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
                subscribed,
                hide ? List.of() : tags,
                hide ? List.of() : attachments,
                hide ? null : poll
        );
    }
}
