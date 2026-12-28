package org.board.message.repository;

import jakarta.persistence.LockModeType;
import org.board.message.domain.Message;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface MessageRepository extends JpaRepository<Message, Long> {

    /** 받은 쪽지함. 보낸 회원을 함께 읽어 쪽지마다 따로 조회하지 않는다. */
    @EntityGraph(attributePaths = "sender")
    Page<Message> findByRecipientIdAndRecipientDeletedAtIsNull(Long recipientId, Pageable pageable);

    /** 보낸 쪽지함. 받는 회원을 함께 읽는다. */
    @EntityGraph(attributePaths = "recipient")
    Page<Message> findBySenderIdAndSenderDeletedAtIsNull(Long senderId, Pageable pageable);

    long countByRecipientIdAndRecipientDeletedAtIsNullAndReadAtIsNull(Long recipientId);

    /** 읽음·지우기용. 양쪽이 동시에 지워도 차례로 처리되어, 늦은 쪽이 상대가 지운 것을 보고 행을 지운다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Message m where m.id = :id")
    Optional<Message> findByIdForUpdate(@Param("id") Long id);

    /**
     * 탈퇴용. 그 회원이 보내거나 받은 쪽지를 모두 id 순으로 잠근다. 아래 두 갱신은 서로 다른 순서로 행을 잠그므로,
     * 먼저 이렇게 잠그지 않으면 쪽지를 주고받은 두 회원이 동시에 탈퇴할 때 교착할 수 있다.
     */
    @Query(value = "select id from message where sender_id = :memberId or recipient_id = :memberId order by id for update",
            nativeQuery = true)
    List<Long> lockAllByMemberId(@Param("memberId") Long memberId);

    /** 탈퇴용. 이미 읽어 둔 회원 엔티티를 이어서 쓰므로 영속성 컨텍스트를 비우지 않는다(아래 둘도 같음). */
    @Modifying(flushAutomatically = true)
    @Query("""
            update Message m set m.senderDeletedAt = :now, m.updatedAt = :now
            where m.sender.id = :memberId and m.senderDeletedAt is null
            """)
    void emptySentBox(@Param("memberId") Long memberId, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Message m set m.recipientDeletedAt = :now, m.updatedAt = :now
            where m.recipient.id = :memberId and m.recipientDeletedAt is null
            """)
    void emptyReceivedBox(@Param("memberId") Long memberId, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true)
    @Query("""
            delete from Message m
            where (m.sender.id = :memberId or m.recipient.id = :memberId)
              and m.senderDeletedAt is not null and m.recipientDeletedAt is not null
            """)
    void deleteDeletedByBoth(@Param("memberId") Long memberId);
}
