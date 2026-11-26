package org.board.report.domain;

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
import org.board.comment.domain.Comment;
import org.board.global.domain.BaseTimeEntity;
import org.board.member.domain.Member;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

/** 댓글 신고(docs/17). 한 회원은 한 댓글을 한 번만 신고한다(기각된 뒤에도). */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"comment_id", "member_id"}))
public class CommentReport extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "comment_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) // 댓글(또는 글)을 지우면 신고도 함께 지워진다
    private Comment comment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReportReason reason;

    @Column(length = 200)
    private String detail;

    /** 관리자가 기각하거나 댓글이 삭제 표시된 시각. null이면 처리되지 않은 신고다. */
    private LocalDateTime dismissedAt;

    protected CommentReport() {
    }

    public CommentReport(Comment comment, Member member, ReportReason reason, String detail) {
        this.comment = comment;
        this.member = member;
        this.reason = reason;
        this.detail = detail;
    }

    public Long getId() {
        return id;
    }

    public Comment getComment() {
        return comment;
    }

    public Member getMember() {
        return member;
    }

    public ReportReason getReason() {
        return reason;
    }

    public String getDetail() {
        return detail;
    }

    public LocalDateTime getDismissedAt() {
        return dismissedAt;
    }
}
