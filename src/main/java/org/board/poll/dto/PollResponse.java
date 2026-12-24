package org.board.poll.dto;

import org.board.poll.domain.Poll;
import org.board.poll.domain.PollOption;

import java.time.Instant;
import java.util.List;

/**
 * 투표와 지금 결과(docs/54). 항목은 만든 순서다. myOptionIds는 로그인한 내가 고른 항목이고, 로그인하지 않았거나
 * 투표하지 않았으면 비어 있다. 다른 회원이 무엇을 골랐는지는 담지 않는다.
 */
public record PollResponse(boolean multiple, Instant endsAt, boolean closed, long voterCount,
                           List<Option> options, List<Long> myOptionIds) {

    public record Option(Long id, String text, long voteCount) {
    }

    public static PollResponse from(Poll poll, List<PollOption> options, List<Long> myOptionIds) {
        return new PollResponse(poll.isMultiple(), poll.getEndsAt(), poll.isClosed(Instant.now()), poll.getVoterCount(),
                options.stream().map(o -> new Option(o.getId(), o.getText(), o.getVoteCount())).toList(), myOptionIds);
    }
}
