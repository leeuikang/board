package org.board.comment.domain;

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

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
public class Comment extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) // 글 삭제 시 DB가 함께 지워 동시 작성과 경합하지 않게 한다
    private Post post;

    @Column(nullable = false, length = 500)
    private String content;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Comment parent; // 최상위 댓글은 null. 답글은 한 단계까지만 둔다

    private LocalDateTime deletedAt; // 답글이 달린 댓글을 지운 표시

    /** 신고로 숨긴 시각(docs/33). null이면 보인다. 글을 잠근 채 CommentRepository의 일괄 갱신으로 바꾼다. */
    private LocalDateTime hiddenAt;

    /** 좋아요·취소·탈퇴 때 댓글의 글을 잠근 채로 CommentRepository에서 바꾼다(docs/37). 엔티티로 바꾸지 않는다. */
    @Column(nullable = false)
    private long likeCount;

    protected Comment() {
    }

    public Comment(Post post, String content, Member member) {
        this.post = post;
        this.content = content;
        this.member = member;
    }

    public Comment(Post post, String content, Member member, Comment parent) {
        this(post, content, member);
        this.parent = parent;
    }

    public boolean isWrittenBy(String email) {
        return member.getEmail().equals(email);
    }

    public void update(String content) {
        this.content = content;
    }

    /**
     * 본문을 마지막으로 고친 시각(docs/51). 고친 적 없거나 삭제 표시됐으면 null이다. updatedAt은 본문 수정과 삭제 표시 때만
     * 바뀐다(좋아요 수·숨김은 일괄 갱신). 엔티티로 바꾸는 값이 더 생기면 이 계산이 어긋난다.
     */
    public LocalDateTime getEditedAt() {
        return isDeleted() || Objects.equals(getCreatedAt(), getUpdatedAt()) ? null : getUpdatedAt();
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public boolean isHidden() {
        return hiddenAt != null;
    }

    public void markDeleted() {
        this.deletedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Post getPost() {
        return post;
    }

    public String getContent() {
        return content;
    }

    public Member getMember() {
        return member;
    }

    public long getLikeCount() {
        return likeCount;
    }

    public Comment getParent() {
        return parent;
    }
}
