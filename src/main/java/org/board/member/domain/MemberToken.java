package org.board.member.domain;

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
import org.board.global.domain.BaseTimeEntity;

import java.time.Instant;

/** 메일로 보내는 일회용 토큰(docs/28·29·32). 원문이 아닌 해시만 저장하고, 한 번 쓰면 다시 쓸 수 없다. */
@Entity
public class MemberToken extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private MemberTokenType type;

    @Column(nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant usedAt;

    /** 이메일 변경(docs/32)에서 바꿀 이메일(정규화한 값). 다른 종류는 null이다. */
    private String newEmail;

    protected MemberToken() {
    }

    public MemberToken(Member member, MemberTokenType type, String tokenHash, Instant expiresAt) {
        this.member = member;
        this.type = type;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
    }

    /** 이메일 변경 토큰(docs/32). */
    public MemberToken(Member member, String tokenHash, Instant expiresAt, String newEmail) {
        this(member, MemberTokenType.EMAIL_CHANGE, tokenHash, expiresAt);
        this.newEmail = newEmail;
    }

    /** 아직 쓰지 않았고 만료되지 않았다. */
    public boolean isUsable(Instant now) {
        return usedAt == null && now.isBefore(expiresAt);
    }

    public String getNewEmail() {
        return newEmail;
    }

    public void use(Instant now) {
        this.usedAt = now;
    }
}
