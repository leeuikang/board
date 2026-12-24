package org.board.poll.repository;

import org.board.poll.domain.PollVote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PollVoteRepository extends JpaRepository<PollVote, Long> {

    @Query("select v from PollVote v join fetch v.pollOption o where o.poll.id = :pollId and v.member.id = :memberId")
    List<PollVote> findByPollIdAndMemberId(@Param("pollId") Long pollId, @Param("memberId") Long memberId);

    /** 글 상세용: 이 이메일의 회원이 고른 항목 id, 항목 순. */
    @Query("select v.pollOption.id from PollVote v where v.pollOption.poll.id = :pollId and v.member.email = :email "
            + "order by v.pollOption.id")
    List<Long> findOptionIdsByPollIdAndMemberEmail(@Param("pollId") Long pollId, @Param("email") String email);
}
