package org.board.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.ConstraintMode;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import org.board.comment.domain.Comment;
import org.board.global.domain.BaseTimeEntity;
import org.board.member.domain.Member;
import org.board.post.domain.Post;
import org.board.report.domain.ReportReason;
import org.board.report.domain.ReportTarget;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

/**
 * 알림(docs/22). 내용은 담지 않고 글·댓글을 가리킨다. 신고 처리 완료 알림(docs/45)은 글·댓글·행동한 회원이 없고
 * 받는 회원 자신의 신고 정보(대상 종류·사유·신고한 시각)만 담는다.
 */
@Entity
public class Notification extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    // FK 없음(V12): FK 확인이 받는 회원 행을 잠가 탈퇴와 교착할 수 있다. 회원 행은 탈퇴해도 지워지지 않는다
    @JoinColumn(name = "recipient_id", nullable = false, foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Member recipient;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private NotificationType type;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "post_id") // 신고 처리 완료 알림(docs/45)이면 null
    @OnDelete(action = OnDeleteAction.CASCADE) // 글을 지우면 DB가 함께 지운다
    private Post post;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "comment_id") // 글에서 부른 멘션(docs/38)이면 null
    @OnDelete(action = OnDeleteAction.CASCADE) // 댓글을 지우면 DB가 함께 지운다
    private Comment comment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id") // 신고 처리 완료 알림(docs/45)이면 null: 처리한 관리자를 드러내지 않는다
    private Member actor;

    // 신고 처리 완료 알림(docs/45)만: 받는 회원 자신의 신고 정보. 다른 알림이면 모두 null
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private ReportTarget reportTarget;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private ReportReason reportReason;

    private LocalDateTime reportedAt;

    private LocalDateTime readAt; // null이면 안 읽음

    protected Notification() {
    }

    /** 댓글을 쓴 회원이 행동한 회원이다. */
    public Notification(Member recipient, NotificationType type, Comment comment) {
        this.recipient = recipient;
        this.type = type;
        this.post = comment.getPost();
        this.comment = comment;
        this.actor = comment.getMember();
    }

    /** 글에서 부른 멘션(docs/38). 글을 쓴 회원이 행동한 회원이고 댓글은 없다. */
    public Notification(Member recipient, Post post) {
        this.recipient = recipient;
        this.type = NotificationType.MENTION;
        this.post = post;
        this.actor = post.getMember();
    }

    /** 신고 처리 완료(docs/45). 승인·기각 어느 쪽인지, 어느 글·댓글인지, 누가 처리했는지는 담지 않는다. */
    public Notification(Member recipient, ReportTarget reportTarget, ReportReason reportReason,
                        LocalDateTime reportedAt) {
        this.recipient = recipient;
        this.type = NotificationType.REPORT_PROCESSED;
        this.reportTarget = reportTarget;
        this.reportReason = reportReason;
        this.reportedAt = reportedAt;
    }

    public Long getId() {
        return id;
    }

    public NotificationType getType() {
        return type;
    }

    public Post getPost() {
        return post;
    }

    public Comment getComment() {
        return comment;
    }

    public Member getActor() {
        return actor;
    }

    public ReportTarget getReportTarget() {
        return reportTarget;
    }

    public ReportReason getReportReason() {
        return reportReason;
    }

    public LocalDateTime getReportedAt() {
        return reportedAt;
    }

    public boolean isRead() {
        return readAt != null;
    }
}
