package org.board.poll.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import org.board.global.domain.BaseTimeEntity;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/** 투표 항목(docs/54). 순서는 만든 순(id)이다. */
@Entity
public class PollOption extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "poll_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Poll poll;

    @Column(name = "option_text", nullable = false, length = 50)
    private String text;

    @Column(nullable = false)
    private long voteCount;

    protected PollOption() {
    }

    public PollOption(Poll poll, String text) {
        this.poll = poll;
        this.text = text;
    }

    public void addVote() {
        voteCount++;
    }

    public void removeVote() {
        voteCount--;
    }

    public Long getId() {
        return id;
    }

    public String getText() {
        return text;
    }

    public long getVoteCount() {
        return voteCount;
    }
}
