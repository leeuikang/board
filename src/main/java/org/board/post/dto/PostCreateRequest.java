package org.board.post.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.board.poll.dto.PollCreateRequest;

import java.util.List;

/** mentionIds는 부를 회원의 id(docs/38), attachmentIds는 먼저 올린 파일의 id(docs/42), poll은 붙일 투표(docs/54). 모두 빼도 된다. */
public record PostCreateRequest(
        @NotBlank(message = "게시판은 필수입니다.")
        @Size(max = 20, message = "게시판 코드는 20자 이하여야 합니다.")
        String board,

        @NotBlank(message = "제목은 필수입니다.")
        @Size(max = 100, message = "제목은 100자 이하여야 합니다.")
        String title,

        @NotBlank(message = "본문은 필수입니다.")
        @Size(max = 5000, message = "본문은 5000자 이하여야 합니다.")
        String content,

        @Size(max = 5, message = "멘션은 5명까지 할 수 있습니다.")
        List<@NotNull(message = "멘션할 회원 id가 올바르지 않습니다.")
                @Positive(message = "멘션할 회원 id가 올바르지 않습니다.") Long> mentionIds,

        // 개수 한도(board.attachment.max-per-post)는 서비스가 본다
        List<@NotNull(message = "파일 id가 올바르지 않습니다.")
                @Positive(message = "파일 id가 올바르지 않습니다.") Long> attachmentIds,

        @Valid PollCreateRequest poll
) {

    /** 멘션·첨부·투표 없이 쓴다. 임시 글 게시(docs/35)도 멘션(docs/38)·첨부(docs/42)·투표(docs/54)가 없다. */
    public PostCreateRequest(String board, String title, String content) {
        this(board, title, content, null, null, null);
    }

    /** 첨부·투표 없이 쓴다. */
    public PostCreateRequest(String board, String title, String content, List<Long> mentionIds) {
        this(board, title, content, mentionIds, null, null);
    }
}
