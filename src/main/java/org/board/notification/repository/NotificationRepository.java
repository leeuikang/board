package org.board.notification.repository;

import org.board.notification.domain.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /** 내 알림 목록. 행동한 회원을 함께 읽어 알림마다 따로 조회하지 않는다. 글·댓글은 id만 쓴다. */
    @EntityGraph(attributePaths = "actor")
    Page<Notification> findByRecipientId(Long recipientId, Pageable pageable);

    long countByRecipientIdAndReadAtIsNull(Long recipientId);

    /**
     * 내 알림 하나를 읽음으로. 이미 읽었으면 처음 읽은 시각을 그대로 둔다. 바뀐 행 수가 0이면 없거나 남의 알림이다.
     * 읽고 고치는 두 단계가 아니라 한 번에 바꿔, 글·댓글 삭제(알림 연쇄 삭제)와 겹쳐도 글을 잠글 필요가 없다.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Notification n set n.readAt = coalesce(n.readAt, :now), n.updatedAt = :now
            where n.id = :id and n.recipient.id = :recipientId
            """)
    int markRead(@Param("id") Long id, @Param("recipientId") Long recipientId, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Notification n set n.readAt = :now, n.updatedAt = :now
            where n.recipient.id = :recipientId and n.readAt is null
            """)
    int markAllRead(@Param("recipientId") Long recipientId, @Param("now") LocalDateTime now);

    /** 댓글이 삭제 표시만 될 때(docs/15) 그 댓글의 알림을 지운다. 실제로 지워지면 FK가 지운다. */
    @Modifying(flushAutomatically = true)
    @Query("delete from Notification n where n.comment.id = :commentId")
    void deleteByCommentId(@Param("commentId") Long commentId);

    /** 오래된 알림 정리(docs/25). 기준 시각 전에 읽은 알림을 한 번에 지운다. 안 읽은 알림(read_at null)은 남는다. */
    @Modifying
    @Query("delete from Notification n where n.readAt < :cutoff")
    int deleteReadBefore(@Param("cutoff") LocalDateTime cutoff);

    /** 탈퇴용. 영속성 컨텍스트를 비우지 않는다: 호출한 쪽이 이미 읽어 둔 회원 엔티티를 이어서 수정하기 때문. */
    @Modifying(flushAutomatically = true)
    @Query("delete from Notification n where n.recipient.id = :recipientId")
    void deleteByRecipientId(@Param("recipientId") Long recipientId);
}
