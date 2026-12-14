package org.board.member.repository;

import org.board.member.domain.MemberBlock;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface MemberBlockRepository extends JpaRepository<MemberBlock, Long> {

    boolean existsByBlockerIdAndBlockedId(Long blockerId, Long blockedId);

    long countByBlockerId(Long blockerId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from MemberBlock b where b.blocker.id = :blockerId and b.blocked.id = :blockedId")
    int deleteByBlockerIdAndBlockedId(@Param("blockerId") Long blockerId, @Param("blockedId") Long blockedId);

    /** 내 차단 목록. 차단한 회원을 함께 읽어 행마다 따로 조회하지 않는다. */
    @EntityGraph(attributePaths = "blocked")
    Page<MemberBlock> findByBlockerId(Long blockerId, Pageable pageable);

    /** 댓글 목록용: memberIds 중 이 이메일의 회원이 차단한 회원의 id. 차단 수와 무관하게 한 번에 읽는다. */
    @Query("select b.blocked.id from MemberBlock b where b.blocker.email = :blockerEmail and b.blocked.id in :memberIds")
    List<Long> findBlockedIdsAmong(@Param("blockerEmail") String blockerEmail,
                                   @Param("memberIds") Collection<Long> memberIds);

    /** 멘션 알림용(docs/38): memberIds 중 이 회원을 차단한 회원의 id. 멘션 수와 무관하게 한 번에 읽는다. */
    @Query("select b.blocker.id from MemberBlock b where b.blocked.id = :blockedId and b.blocker.id in :memberIds")
    List<Long> findBlockerIdsAmong(@Param("blockedId") Long blockedId, @Param("memberIds") Collection<Long> memberIds);

    /** 탈퇴용. 그 회원이 한 차단과 그 회원을 대상으로 한 차단을 모두 지운다. 이미 읽어 둔 회원 엔티티를 이어서 쓰므로 비우지 않는다. */
    @Modifying(flushAutomatically = true)
    @Query("delete from MemberBlock b where b.blocker.id = :memberId or b.blocked.id = :memberId")
    void deleteAllByMemberId(@Param("memberId") Long memberId);
}
