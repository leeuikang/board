package org.board.member.domain;

import jakarta.persistence.ConstraintMode;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.board.global.domain.BaseTimeEntity;

/** 회원 차단(docs/30). 한쪽 방향이고 차단당한 회원에게 알리지 않는다. 한 회원은 같은 회원을 한 번만 차단한다. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"blocker_id", "blocked_id"}))
public class MemberBlock extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "blocker_id", nullable = false)
    private Member blocker;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    // FK 없음(V19): FK 확인이 대상 회원 행을 잠가, 서로 동시에 차단하면 교착할 수 있다. 회원 행은 탈퇴해도 지워지지 않는다
    @JoinColumn(name = "blocked_id", nullable = false, foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Member blocked;

    protected MemberBlock() {
    }

    public MemberBlock(Member blocker, Member blocked) {
        this.blocker = blocker;
        this.blocked = blocked;
    }

    public Long getId() {
        return id;
    }

    public Member getBlocker() {
        return blocker;
    }

    public Member getBlocked() {
        return blocked;
    }
}
