package org.board.audit.domain;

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

/**
 * 관리자 작업 기록(docs/40). 대상은 id(게시판은 코드)만 담고 FK를 두지 않아, 대상이 지워져도 남는다.
 * 지운 글·댓글의 내용, 정지 사유, 이메일은 담지 않는다.
 */
@Entity
public class AdminAuditLog extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    // FK 없음(V27): FK 확인이 관리자 회원 행을 잠가 기존 잠금 순서와 엇갈리지 않게 한다. 회원 행은 탈퇴해도 지워지지 않는다
    @JoinColumn(name = "admin_id", nullable = false, foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Member admin;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private AdminAuditAction action;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AdminAuditTargetType targetType;

    @Column(nullable = false, length = 50)
    private String targetId;

    @Column(length = 100)
    private String detail;

    protected AdminAuditLog() {
    }

    public AdminAuditLog(Member admin, AdminAuditAction action, String targetId, String detail) {
        this.admin = admin;
        this.action = action;
        this.targetType = action.getTargetType();
        this.targetId = targetId;
        this.detail = detail;
    }

    public Long getId() {
        return id;
    }

    public Member getAdmin() {
        return admin;
    }

    public AdminAuditAction getAction() {
        return action;
    }

    public AdminAuditTargetType getTargetType() {
        return targetType;
    }

    public String getTargetId() {
        return targetId;
    }

    public String getDetail() {
        return detail;
    }
}
