package org.board.comment.dto;

import org.springframework.data.domain.Page;

import java.util.List;

public record MyCommentPageResponse(
        List<MyCommentResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static MyCommentPageResponse from(Page<MyCommentResponse> page) {
        return new MyCommentPageResponse(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
