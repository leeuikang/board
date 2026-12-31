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
import java.util.Collection;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /** 내 알림 목록. 행동한 회원을 함께 읽어 알림마다 따로 조회하지 않는다. 글·댓글은 id만 쓴다. */
    @EntityGraph(attributePaths = "actor")
    Page<Notification> findByRecipientId(Long recipientId, Pageable pageable);

    long countByRecipientIdAndReadAtIsNull(Long recipientId);

    /**
     * 새 최상위 댓글을 그 글의 구독자들에게 알린다(docs/61). 구독자 수와 무관하게 쿼리 한 번이다. 시각은 댓글의 작성 시각을 쓴다
     * (JPQL insert는 auditing을 거치지 않음). 댓글을 쓴 본인·이 댓글에서 멘션된 회원(mentionedIds)·쓴 사람을 차단한 회원·
     * 이 종류를 끈 회원·이 글의 안 읽은 구독 알림이 이미 있는 회원은 뺀다. 탈퇴한 회원은 구독이 지워져 있고, 글 작성자는 구독할 수 없다.
     * 글을 잠근 채 부르므로 같은 글의 안 읽은 구독 알림이 두 개 생기지 않는다.
     */
    @Modifying(flushAutomatically = true)
    @Query("""
            insert into Notification (recipient, type, post, comment, actor, createdAt, updatedAt)
            select s.member, org.board.notification.domain.NotificationType.SUBSCRIBED_COMMENT,
                   c.post, c, c.member, c.createdAt, c.createdAt
            from PostSubscription s join Comment c on c.post.id = s.post.id
            where c.id = :commentId and s.member.id <> c.member.id and s.member.id not in :mentionedIds
              and not exists (select 1 from MemberBlock b
                              where b.blocker.id = s.member.id and b.blocked.id = c.member.id)
              and not exists (select 1 from NotificationSetting t where t.member.id = s.member.id
                              and t.type = org.board.notification.domain.NotificationType.SUBSCRIBED_COMMENT)
              and not exists (select 1 from Notification n
                              where n.recipient.id = s.member.id and n.post.id = c.post.id and n.readAt is null
                              and n.type = org.board.notification.domain.NotificationType.SUBSCRIBED_COMMENT)
            """)
    int insertForSubscribers(@Param("commentId") Long commentId, @Param("mentionedIds") Collection<Long> mentionedIds);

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
