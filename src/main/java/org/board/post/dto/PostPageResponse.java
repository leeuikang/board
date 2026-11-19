package org.board.post.dto;

import org.springframework.data.domain.Page;

import java.util.List;

public record PostPageResponse(
        List<PostSummaryResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static PostPageResponse from(Page<PostSummaryResponse> page) {
        return new PostPageResponse(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
