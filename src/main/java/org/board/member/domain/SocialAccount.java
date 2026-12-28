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

/** 회원에 연결된 소셜 계정(docs/56). 제공자와 subject의 짝으로 회원을 찾는다. 연결한 시각은 만든 시각이다. */
@Entity
public class SocialAccount extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SocialProvider provider;

    /** 제공자의 회원 식별자(ID 토큰의 sub). 로그·응답에 내보내지 않는다. */
    @Column(nullable = false)
    private String subject;

    protected SocialAccount() {
    }

    public SocialAccount(Member member, SocialProvider provider, String subject) {
        this.member = member;
        this.provider = provider;
        this.subject = subject;
    }

    public Member getMember() {
        return member;
    }

    public SocialProvider getProvider() {
        return provider;
    }
}
