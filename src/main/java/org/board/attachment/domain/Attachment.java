package org.board.attachment.domain;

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
import org.board.post.domain.Post;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * 글에 붙이는 이미지(docs/42). 올린 직후에는 어느 글에도 붙지 않고(post가 null), 글 작성·수정에서 붙인다.
 * 파일은 디스크에 storedName으로 두고, 원래 이름은 경로에 쓰지 않는다.
 */
@Entity
public class Attachment extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploader_id", nullable = false)
    private Member uploader;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "post_id")
    @OnDelete(action = OnDeleteAction.SET_NULL) // 글을 지우면 떼어지고, 고아 파일 정리가 지운다
    private Post post;

    @Column(nullable = false, length = 36, unique = true)
    private String storedName;

    @Column(nullable = false, length = 255)
    private String originalName;

    @Column(nullable = false, length = 20)
    private String contentType;

    @Column(nullable = false)
    private long size;

    protected Attachment() {
    }

    public Attachment(Member uploader, String storedName, String originalName, String contentType, long size) {
        this.uploader = uploader;
        this.storedName = storedName;
        this.originalName = originalName;
        this.contentType = contentType;
        this.size = size;
    }

    public void attachTo(Post post) {
        this.post = post;
    }

    public void detach() {
        this.post = null;
    }

    public boolean isUploadedBy(Long memberId) {
        return uploader.getId().equals(memberId);
    }

    public Long getId() {
        return id;
    }

    public Member getUploader() {
        return uploader;
    }

    /** 붙지 않았으면 null. */
    public Post getPost() {
        return post;
    }

    public String getStoredName() {
        return storedName;
    }

    public String getOriginalName() {
        return originalName;
    }

    public String getContentType() {
        return contentType;
    }

    public long getSize() {
        return size;
    }
}
