package org.board.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.board.global.domain.BaseTimeEntity;
import org.board.member.domain.Member;

/** 회원이 끈 알림 종류(docs/39). 행이 없으면 그 종류를 받는다. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"member_id", "type"}))
public class NotificationSetting extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private NotificationType type;

    protected NotificationSetting() {
    }

    public NotificationSetting(Member member, NotificationType type) {
        this.member = member;
        this.type = type;
    }

    public NotificationType getType() {
        return type;
    }
}
