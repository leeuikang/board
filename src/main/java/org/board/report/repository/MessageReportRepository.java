package org.board.report.repository;

import jakarta.persistence.LockModeType;
import org.board.report.domain.MessageReport;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface MessageReportRepository extends JpaRepository<MessageReport, Long> {

    boolean existsByMessageId(Long messageId);

    /** 처리되지 않은 신고 목록. 조회하는 관리자가 보낸 쪽지는 뺀다. 보낸 회원을 함께 읽어 신고마다 따로 조회하지 않는다. */
    @EntityGraph(attributePaths = "sender")
    Page<MessageReport> findByProcessedAtIsNullAndSenderIdNot(Long adminId, Pageable pageable);

    /** 승인할 때 신고 행보다 먼저 잠글 보낸 회원의 id. 엔티티를 읽지 않아, 잠근 뒤 읽는 신고가 최신 상태다. */
    @Query("select r.sender.id from MessageReport r where r.messageId = :messageId")
    Optional<Long> findSenderIdByMessageId(@Param("messageId") Long messageId);

    /** 기각·승인용. 겹치면 차례로 처리되어 늦은 쪽이 이미 처리된 것을 본다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from MessageReport r where r.messageId = :messageId")
    Optional<MessageReport> findByMessageIdForUpdate(@Param("messageId") Long messageId);

    /** 처리된 지 보관 기간이 지난 신고의 쪽지 내용과 설명을 비운다. 행은 남아 다시 신고할 수 없다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MessageReport r set r.content = null, r.detail = null, r.updatedAt = :now
            where r.processedAt < :before and r.content is not null
            """)
    int clearContentProcessedBefore(@Param("before") LocalDateTime before, @Param("now") LocalDateTime now);
}
