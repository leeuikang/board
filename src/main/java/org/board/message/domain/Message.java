package org.board.message.domain;

import jakarta.persistence.Column;
import jakarta.persistence.ConstraintMode;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import org.board.global.domain.BaseTimeEntity;
import org.board.member.domain.Member;

import java.time.LocalDateTime;

/** 쪽지(docs/55). 보낸 회원과 받은 회원만 보고, 각자 자기 쪽지함에서 따로 지운다. */
@Entity
public class Message extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id", nullable = false)
    private Member sender;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    // FK 없음(V34): FK 확인이 받는 회원 행을 잠가, 서로 동시에 보내면 교착할 수 있다. 회원 행은 탈퇴해도 지워지지 않는다
    @JoinColumn(name = "recipient_id", nullable = false, foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Member recipient;

    @Column(nullable = false, length = 1000)
    private String content;

    private LocalDateTime readAt; // null이면 안 읽음

    private LocalDateTime senderDeletedAt; // 보낸 쪽지함에서 지운 시각

    private LocalDateTime recipientDeletedAt; // 받은 쪽지함에서 지운 시각

    protected Message() {
    }

    public Message(Member sender, Member recipient, String content) {
        this.sender = sender;
        this.recipient = recipient;
        this.content = content;
    }

    public Long getId() {
        return id;
    }

    public Member getSender() {
        return sender;
    }

    public Member getRecipient() {
        return recipient;
    }

    public String getContent() {
        return content;
    }

    public boolean isRead() {
        return readAt != null;
    }

    /** 이 회원의 보낸 쪽지함에 있는지. */
    public boolean isInSentBoxOf(Long memberId) {
        return sender.getId().equals(memberId) && senderDeletedAt == null;
    }

    /** 이 회원의 받은 쪽지함에 있는지. */
    public boolean isInReceivedBoxOf(Long memberId) {
        return recipient.getId().equals(memberId) && recipientDeletedAt == null;
    }

    /** 이미 읽었으면 처음 읽은 시각을 그대로 둔다. */
    public void read(LocalDateTime now) {
        if (readAt == null) {
            readAt = now;
        }
    }

    public void deleteFromSentBox(LocalDateTime now) {
        senderDeletedAt = now;
    }

    public void deleteFromReceivedBox(LocalDateTime now) {
        recipientDeletedAt = now;
    }

    public boolean isDeletedByBoth() {
        return senderDeletedAt != null && recipientDeletedAt != null;
    }
}
