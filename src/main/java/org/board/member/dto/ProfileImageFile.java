package org.board.member.dto;

import org.springframework.core.io.Resource;

/** 프로필 이미지 받기 응답에 쓸 값. 헤더는 컨트롤러가 붙인다. */
public record ProfileImageFile(String contentType, Resource content) {
}
