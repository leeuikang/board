package org.board.comment.domain;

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

/** 댓글 좋아요(docs/37). 글 좋아요(PostLike)와 같은 모양이다. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"comment_id", "member_id"}))
public class CommentLike extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "comment_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) // 댓글·글 삭제 시 DB가 함께 지운다
    private Comment comment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    protected CommentLike() {
    }

    public CommentLike(Comment comment, Member member) {
        this.comment = comment;
        this.member = member;
    }

    public Long getId() {
        return id;
    }
}
