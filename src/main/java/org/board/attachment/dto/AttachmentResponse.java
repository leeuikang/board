package org.board.attachment.dto;

import org.board.attachment.domain.Attachment;

/** url은 파일 받기 경로(GET /api/attachments/{id}). contentType은 올릴 때 파일 앞부분으로 확인한 형식이다. */
public record AttachmentResponse(Long id, String originalName, String contentType, long size, String url) {

    public static AttachmentResponse from(Attachment attachment) {
        return new AttachmentResponse(attachment.getId(), attachment.getOriginalName(), attachment.getContentType(),
                attachment.getSize(), "/api/attachments/" + attachment.getId());
    }
}
