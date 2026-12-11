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
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * 글 수정 이력(docs/36). 글의 제목·본문이 바뀔 때 바뀌기 전 값을 남긴다. 작성 시각(createdAt)이 바뀐 시각이다.
 * 작성자와 관리자만 본다. 게시판은 남기지 않는다.
 */
@Entity
public class PostRevision extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) // 글 삭제 시 DB가 함께 지운다
    private Post post;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    protected PostRevision() {
    }

    /** 바뀌기 전 글의 제목·본문을 남긴다. 글을 고치기 전에 만든다. */
    public PostRevision(Post post) {
        this.post = post;
        this.title = post.getTitle();
        this.content = post.getContent();
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getContent() {
        return content;
    }
}
