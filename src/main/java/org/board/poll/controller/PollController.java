package org.board.poll.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.board.global.config.ApiErrors;
import org.board.global.exception.ErrorCode;
import org.board.poll.dto.PollResponse;
import org.board.poll.dto.PollVoteRequest;
import org.board.poll.service.PollService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 글의 투표에 참여한다(docs/54). 투표는 글 작성의 poll로 만들고, 결과는 글 상세에 나온다. */
@Tag(name = "투표")
@RestController
@RequestMapping("/api/posts/{id}/poll/vote")
public class PollController {

    private final PollService pollService;

    public PollController(PollService pollService) {
        this.pollService = pollService;
    }

    @Operation(summary = "투표하기·바꾸기", description = "이전에 고른 항목을 optionIds로 바꾼다.")
    @ApiErrors({ErrorCode.INVALID_POLL_OPTION, ErrorCode.SINGLE_CHOICE_POLL, ErrorCode.EMAIL_NOT_VERIFIED,
            ErrorCode.POST_NOT_FOUND, ErrorCode.POLL_NOT_FOUND, ErrorCode.POLL_CLOSED})
    @PutMapping
    public PollResponse vote(Principal principal, @PathVariable Long id, @Valid @RequestBody PollVoteRequest request) {
        return pollService.vote(principal.getName(), id, request);
    }

    @Operation(summary = "투표 취소 (투표하지 않았어도 204)")
    @ApiErrors({ErrorCode.POST_NOT_FOUND, ErrorCode.POLL_NOT_FOUND, ErrorCode.POLL_CLOSED})
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(Principal principal, @PathVariable Long id) {
        pollService.cancel(principal.getName(), id);
    }
}
