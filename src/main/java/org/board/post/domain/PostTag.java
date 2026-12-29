package org.board.post.domain;

import jakarta.persistence.Column;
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
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.Locale;

/** 글에 붙인 태그(docs/59). 순서는 붙인 순(id)이다. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(name = "uk_post_tag_post_name", columnNames = {"post_id", "name"}))
public class PostTag extends BaseTimeEntity {

    /** 요청의 태그 하나: 앞뒤 공백을 뺀 글자·숫자·_·- 1–20자. */
    public static final String PATTERN = "\\s*[\\p{L}\\p{N}_-]{1,20}\\s*";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Post post;

    @Column(nullable = false, length = 40) // 20자보다 긴 이유는 V37
    private String name;

    protected PostTag() {
    }

    /** name은 {@link #normalize}를 거친 값이다. */
    public PostTag(Post post, String name) {
        this.post = post;
        this.name = name;
    }

    /**
     * 저장하고 찾을 때 같은 모양이 되도록 앞뒤 공백을 빼고 소문자로 바꾼다.
     * İ는 소문자로 바꾸면 i 뒤에 결합 문자(U+0307)가 붙어 PATTERN에 맞지 않으므로 뗀다.
     */
    public static String normalize(String tag) {
        return tag.strip().toLowerCase(Locale.ROOT).replace("\u0307", "");
    }

    public Long getId() {
        return id;
    }

    public Post getPost() {
        return post;
    }

    public String getName() {
        return name;
    }
}
