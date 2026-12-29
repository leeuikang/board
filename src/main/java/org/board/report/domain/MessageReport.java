package org.board.report.domain;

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
import org.board.global.domain.BaseTimeEntity;
import org.board.member.domain.Member;
import org.board.message.domain.Message;

import java.time.LocalDateTime;

/**
 * 쪽지 신고(docs/57). 받은 회원만 신고하므로 쪽지마다 하나뿐이다(처리된 뒤에도).
 * 쪽지는 양쪽이 지우면 행이 없어지므로 내용·보낸 회원·보낸 시각을 복사해 둔다.
 */
@Entity
public class MessageReport extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 이미 지워진 쪽지일 수 있어 FK 없이 id만 둔다. */
    @Column(nullable = false, unique = true)
    private Long messageId;

    /** 신고한(쪽지를 받은) 회원. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    // FK 없음(V36): FK 확인이 보낸 회원 행을 잠가, 서로의 쪽지를 동시에 신고하면 교착할 수 있다
    @JoinColumn(name = "sender_id", nullable = false, foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Member sender;

    @Column(length = 1000)
    private String content; // 처리되고 보관 기간이 지나면 null

    @Column(nullable = false)
    private LocalDateTime sentAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReportReason reason;

    @Column(length = 200)
    private String detail; // content와 함께 비운다

    /** 관리자가 기각하거나 승인한 시각. null이면 처리되지 않은 신고다. */
    private LocalDateTime processedAt;

    protected MessageReport() {
    }

    public MessageReport(Message message, ReportReason reason, String detail) {
        this.messageId = message.getId();
        this.member = message.getRecipient();
        this.sender = message.getSender();
        this.content = message.getContent();
        this.sentAt = message.getCreatedAt();
        this.reason = reason;
        this.detail = detail;
    }

    public Long getId() {
        return id;
    }

    public Long getMessageId() {
        return messageId;
    }

    public Member getMember() {
        return member;
    }

    public Member getSender() {
        return sender;
    }

    public String getContent() {
        return content;
    }

    public LocalDateTime getSentAt() {
        return sentAt;
    }

    public ReportReason getReason() {
        return reason;
    }

    public String getDetail() {
        return detail;
    }

    public boolean isSentBy(Long memberId) {
        return sender.getId().equals(memberId);
    }

    public boolean isProcessed() {
        return processedAt != null;
    }

    public void process(LocalDateTime now) {
        processedAt = now;
    }
}
