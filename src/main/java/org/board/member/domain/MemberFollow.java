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

/** 회원 팔로우(docs/60). 한쪽 방향이고 상대에게 알리지 않는다. 한 회원은 같은 회원을 한 번만 팔로우한다. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"follower_id", "followed_id"}))
public class MemberFollow extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "follower_id", nullable = false)
    private Member follower;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    // FK 없음(V38): FK 확인이 대상 회원 행을 잠가, 서로 동시에 팔로우하면 교착할 수 있다. 회원 행은 탈퇴해도 지워지지 않는다
    @JoinColumn(name = "followed_id", nullable = false, foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Member followed;

    protected MemberFollow() {
    }

    public MemberFollow(Member follower, Member followed) {
        this.follower = follower;
        this.followed = followed;
    }

    public Long getId() {
        return id;
    }

    public Member getFollower() {
        return follower;
    }

    public Member getFollowed() {
        return followed;
    }
}
