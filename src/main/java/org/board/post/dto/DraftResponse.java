package org.board.post.dto;

import org.board.post.domain.PostDraft;

import java.time.LocalDateTime;

/** board는 저장한 게시판 코드 그대로다(게시할 때 확인). */
public record DraftResponse(
        Long id,
        String board,
        String title,
        String content,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static DraftResponse from(PostDraft draft) {
        return new DraftResponse(draft.getId(), draft.getBoardCode(), draft.getTitle(), draft.getContent(),
                draft.getCreatedAt(), draft.getUpdatedAt());
    }
}
