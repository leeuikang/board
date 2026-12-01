package org.board.post.dto;

import org.board.global.dto.PageResponse;

/** 회원 글 목록(docs/27). 글이 없어도 화면 제목에 쓸 수 있게 회원 닉네임을 함께 담는다. */
public record MemberPostsResponse(String nickname, PageResponse<PostSummaryResponse> posts) {
}
