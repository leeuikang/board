package org.board.poll.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import org.board.global.domain.BaseTimeEntity;
import org.board.post.domain.Post;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;

/** 글에 붙인 투표(docs/54). 글을 쓸 때만 만들고 고치지 않는다. 수는 글을 잠근 채로 투표 기록과 함께 바꾼다. */
@Entity
public class Poll extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false, unique = true)
    @OnDelete(action = OnDeleteAction.CASCADE) // 글 삭제 시 DB가 함께 지운다
    private Post post;

    @Column(nullable = false)
    private boolean multiple;

    private Instant endsAt; // null이면 마감이 없다

    @Column(nullable = false)
    private long voterCount;

    protected Poll() {
    }

    public Poll(Post post, boolean multiple, Instant endsAt) {
        this.post = post;
        this.multiple = multiple;
        this.endsAt = endsAt;
    }

    public boolean isClosed(Instant now) {
        return endsAt != null && !now.isBefore(endsAt);
    }

    public void addVoter() {
        voterCount++;
    }

    public void removeVoter() {
        voterCount--;
    }

    public Long getId() {
        return id;
    }

    public boolean isMultiple() {
        return multiple;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public long getVoterCount() {
        return voterCount;
    }
}
