package org.board.attachment.dto;

import org.board.attachment.domain.Attachment;

import java.time.LocalDateTime;

/** 글에 붙지 않은 내 파일 목록의 한 줄(docs/52). 올리기 응답에 올린 시각을 더했다. */
public record UnattachedFileResponse(Long id, String originalName, String contentType, long size, String url,
                                     LocalDateTime createdAt) {

    public static UnattachedFileResponse from(Attachment attachment) {
        AttachmentResponse base = AttachmentResponse.from(attachment);
        return new UnattachedFileResponse(base.id(), base.originalName(), base.contentType(), base.size(), base.url(),
                attachment.getCreatedAt());
    }
}
