package org.board.post.dto;

import org.board.post.domain.PostDraft;

import java.time.LocalDateTime;

/** 내 임시 글 목록의 항목. 본문은 뺀다(docs/35). */
public record DraftSummaryResponse(
        Long id,
        String board,
        String title,
        LocalDateTime updatedAt
) {
    public static DraftSummaryResponse from(PostDraft draft) {
        return new DraftSummaryResponse(draft.getId(), draft.getBoardCode(), draft.getTitle(), draft.getUpdatedAt());
    }
}
