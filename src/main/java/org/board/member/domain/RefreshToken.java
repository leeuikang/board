package org.board.member.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import org.board.global.domain.BaseTimeEntity;

import java.time.Instant;

/** JWT 모드의 리프레시 토큰. 원문이 아닌 해시만 저장한다(docs/12). 폐기는 리포지토리의 조건부 갱신으로 한다. */
@Entity
public class RefreshToken extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Column(nullable = false, unique = true, length = 64)
    private String tokenHash;

    /** 같은 로그인에서 회전으로 이어진 토큰들이 공유하는 값. */
    @Column(nullable = false, length = 36)
    private String familyId;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant revokedAt;

    protected RefreshToken() {
    }

    public RefreshToken(Member member, String tokenHash, String familyId, Instant expiresAt) {
        this.member = member;
        this.tokenHash = tokenHash;
        this.familyId = familyId;
        this.expiresAt = expiresAt;
    }

    public Member getMember() {
        return member;
    }

    public String getFamilyId() {
        return familyId;
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    /** cutoff 이전(같은 시각 포함)에 폐기됐는가. 아직 폐기되지 않았으면 false. */
    public boolean isRevokedAtOrBefore(Instant cutoff) {
        return revokedAt != null && !revokedAt.isAfter(cutoff);
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }
}
