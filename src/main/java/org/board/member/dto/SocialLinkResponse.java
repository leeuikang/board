package org.board.member.dto;

/** 브라우저가 이동할 연결 주소(docs/56). 한 번만 쓸 수 있고, 이 응답이 준 쿠키가 있는 브라우저에서만 열린다. */
public record SocialLinkResponse(String url) {
}
