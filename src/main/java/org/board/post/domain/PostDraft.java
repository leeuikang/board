package org.board.post.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import org.board.global.domain.BaseTimeEntity;
import org.board.member.domain.Member;

/**
 * 임시 글(docs/35). 글과 따로 저장해 글을 읽는 쿼리에 섞이지 않는다. 본인만 다룬다.
 * 덜 쓴 상태라 게시판·제목·본문이 비어 있을 수 있고, 게시할 때 글 작성과 같은 확인을 거친다.
 */
@Entity
public class PostDraft extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    /** 게시할 때 확인하므로 없는 게시판 코드도 저장된다. */
    @Column(length = 20)
    private String boardCode;

    @Column(length = 100)
    private String title;

    @Column(columnDefinition = "text")
    private String content;

    protected PostDraft() {
    }

    public PostDraft(Member member, String boardCode, String title, String content) {
        this.member = member;
        update(boardCode, title, content);
    }

    public void update(String boardCode, String title, String content) {
        this.boardCode = boardCode;
        this.title = title;
        this.content = content;
    }

    public Long getId() {
        return id;
    }

    public String getBoardCode() {
        return boardCode;
    }

    public String getTitle() {
        return title;
    }

    public String getContent() {
        return content;
    }
}
