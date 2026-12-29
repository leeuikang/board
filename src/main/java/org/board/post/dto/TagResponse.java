package org.board.post.dto;

/** 태그 목록의 한 줄(docs/59). postCount는 전체 글 목록에 나오는 글만 센다. */
public record TagResponse(String name, long postCount) {
}
