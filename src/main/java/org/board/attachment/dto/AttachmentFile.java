package org.board.attachment.dto;

import org.springframework.core.io.Resource;

/** 파일 받기 응답에 쓸 값. 헤더는 컨트롤러가 붙인다. */
public record AttachmentFile(String originalName, String contentType, long size, Resource content) {
}
