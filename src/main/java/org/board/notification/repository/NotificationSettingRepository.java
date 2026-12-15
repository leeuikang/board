package org.board.notification.repository;

import org.board.notification.domain.NotificationSetting;
import org.board.notification.domain.NotificationType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/** 끈 알림 종류(docs/39). 알림을 만들 때는 잠그지 않고 읽는다. */
public interface NotificationSettingRepository extends JpaRepository<NotificationSetting, Long> {

    @Query("select s.type from NotificationSetting s where s.member.id = :memberId")
    List<NotificationType> findTypesByMemberId(@Param("memberId") Long memberId);

    /** 댓글·답글 알림용: 이 회원이 이 종류를 껐는지. */
    boolean existsByMemberIdAndType(Long memberId, NotificationType type);

    /** 멘션 알림용: memberIds 중 이 종류를 끈 회원의 id. 받는 회원 수와 무관하게 한 번에 읽는다. */
    @Query("select s.member.id from NotificationSetting s where s.type = :type and s.member.id in :memberIds")
    List<Long> findMemberIdsDisabledAmong(@Param("type") NotificationType type,
                                          @Param("memberIds") Collection<Long> memberIds);

    @Modifying(flushAutomatically = true)
    @Query("delete from NotificationSetting s where s.member.id = :memberId and s.type in :types")
    void deleteByMemberIdAndTypeIn(@Param("memberId") Long memberId,
                                   @Param("types") Collection<NotificationType> types);

    /** 탈퇴용. 이미 읽어 둔 회원 엔티티를 이어서 쓰므로 영속성 컨텍스트를 비우지 않는다. */
    @Modifying(flushAutomatically = true)
    @Query("delete from NotificationSetting s where s.member.id = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}
