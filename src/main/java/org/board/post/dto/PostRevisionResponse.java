package org.board.post.dto;

import org.board.post.domain.PostRevision;

import java.time.LocalDateTime;

/** 글 수정 이력 항목(docs/36). editedAt은 이 제목·본문이 다음 내용으로 바뀐 시각이다. */
public record PostRevisionResponse(
        Long id,
        String title,
        String content,
        LocalDateTime editedAt
) {

    public static PostRevisionResponse from(PostRevision revision) {
        return new PostRevisionResponse(revision.getId(), revision.getTitle(), revision.getContent(),
                revision.getCreatedAt());
    }
}
