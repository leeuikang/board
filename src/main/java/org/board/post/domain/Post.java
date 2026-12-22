package org.board.post.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import org.board.board.domain.Board;
import org.board.global.domain.BaseTimeEntity;
import org.board.member.domain.Member;

import java.time.LocalDateTime;

@Entity
public class Post extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(nullable = false, columnDefinition = "text") // PostgreSQL에서 @Lob은 oid가 되어 lower()·like가 깨지므로 text로 고정
    private String content;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "board_id", nullable = false)
    private Board board; // 글 수정으로 옮길 수 있다(docs/23)

    /** 상세 조회할 때마다 DB에서 한 번에 올린다(PostRepository.incrementViewCount). 엔티티로 바꾸지 않는다. */
    @Column(nullable = false)
    private long viewCount;

    /** 좋아요·취소·탈퇴 때 글을 잠근 채로 PostRepository에서 바꾼다. 정렬용으로 좋아요 행 수와 같게 유지한다. */
    @Column(nullable = false)
    private long likeCount;

    /** 댓글·답글 작성·삭제 때 글을 잠근 채로 PostRepository에서 바꾼다. 삭제 표시된 댓글은 세지 않는다(docs/16). */
    @Column(nullable = false)
    private long commentCount;

    /** 관리자가 고정한 시각(docs/24). null이면 고정되지 않은 글. PostRepository에서 일괄 갱신으로 바꿔 updatedAt을 건드리지 않는다. */
    private LocalDateTime pinnedAt;

    /**
     * 신고로 숨긴 시각(docs/33). null이면 보인다. 글을 잠근 채 PostRepository의 일괄 갱신으로 바꿔 updatedAt을 건드리지 않는다.
     * 엔티티로 바꾸지 않는다.
     */
    private LocalDateTime hiddenAt;

    /**
     * 제목·본문을 마지막으로 고친 시각(docs/49). null이면 고친 적 없는 글. 수정 이력(docs/36)을 남기는 수정에서만 바뀌고,
     * 그 이력의 createdAt과 같다. 게시판 이동·첨부 변경은 바꾸지 않는다.
     */
    private LocalDateTime editedAt;

    protected Post() {
    }

    public Post(String title, String content, Member member, Board board) {
        this.title = title;
        this.content = content;
        this.member = member;
        this.board = board;
    }

    public boolean isWrittenBy(String email) {
        return member.getEmail().equals(email);
    }

    public boolean isHidden() {
        return hiddenAt != null;
    }

    /** editedAt은 이 수정으로 남긴 이력의 시각(docs/49). */
    public void update(String title, String content, LocalDateTime editedAt) {
        this.title = title;
        this.content = content;
        this.editedAt = editedAt;
    }

    public void moveTo(Board board) {
        this.board = board;
    }

    public Board getBoard() {
        return board;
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

    public LocalDateTime getEditedAt() {
        return editedAt;
    }

    public long getViewCount() {
        return viewCount;
    }

    public long getLikeCount() {
        return likeCount;
    }

    public long getCommentCount() {
        return commentCount;
    }

    public Member getMember() {
        return member;
    }
}
