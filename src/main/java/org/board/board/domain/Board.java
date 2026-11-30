package org.board.board.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import org.board.global.domain.BaseTimeEntity;

/** 게시판(docs/23). 코드는 만들 때만 정하고 바꾸지 않는다. adminOnly면 관리자만 글을 쓰고 전체 목록에서 빠진다(공지). */
@Entity
public class Board extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20, updatable = false)
    private String code;

    @Column(nullable = false, length = 30)
    private String name;

    @Column(nullable = false)
    private boolean adminOnly;

    protected Board() {
    }

    public Board(String code, String name, boolean adminOnly) {
        this.code = code;
        this.name = name;
        this.adminOnly = adminOnly;
    }

    public void update(String name, boolean adminOnly) {
        this.name = name;
        this.adminOnly = adminOnly;
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public boolean isAdminOnly() {
        return adminOnly;
    }
}
