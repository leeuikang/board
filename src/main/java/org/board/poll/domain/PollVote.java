package org.board.poll.domain;

import jakarta.persistence.Entity;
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
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/** 회원이 고른 항목 하나(docs/54). 여러 개를 고르면 여러 행이다. 누가 골랐는지는 응답에 담지 않는다. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"poll_option_id", "member_id"}))
public class PollVote extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "poll_option_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private PollOption pollOption;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    protected PollVote() {
    }

    public PollVote(PollOption pollOption, Member member) {
        this.pollOption = pollOption;
        this.member = member;
    }

    public PollOption getPollOption() {
        return pollOption;
    }
}
