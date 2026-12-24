package org.board.comment.repository;

import org.board.comment.domain.Comment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface CommentRepository extends JpaRepository<Comment, Long> {

    /** 최상위 댓글만. */
    @EntityGraph(attributePaths = "member")
    Page<Comment> findByPostIdAndParentIsNull(Long postId, Pageable pageable);

    /**
     * 최상위 댓글의 좋아요순(docs/48). 삭제 표시된 댓글은 맨 뒤, 그 밖에는 좋아요 수 순이고 같으면 최신 댓글 먼저.
     * 정렬은 쿼리에 있으므로 Pageable에는 정렬을 주지 않는다.
     */
    @EntityGraph(attributePaths = "member")
    @Query(value = "select c from Comment c where c.post.id = :postId and c.parent is null"
            + " order by case when c.deletedAt is null then 0 else 1 end, c.likeCount desc, c.id desc",
            countQuery = "select count(c) from Comment c where c.post.id = :postId and c.parent is null")
    Page<Comment> findTopLevelByLikes(@Param("postId") Long postId, Pageable pageable);

    @EntityGraph(attributePaths = "member")
    Page<Comment> findByParentId(Long parentId, Pageable pageable);

    /** 삭제 표시된 댓글은 내 댓글이 아니다. */
    @EntityGraph(attributePaths = "post")
    Page<Comment> findByMemberEmailAndDeletedAtIsNull(String email, Pageable pageable);

    boolean existsByParentId(Long parentId);

    /**
     * 신고 자동 숨김·해제(docs/33). 댓글이 달린 글을 잠근 뒤 부른다. 일괄 갱신이라 updatedAt은 바뀌지 않는다.
     * 이미 숨겼거나(숨김) 숨기지 않았으면(해제) 0이다.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Comment c set c.hiddenAt = :now where c.id = :id and c.hiddenAt is null")
    int hide(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Comment c set c.hiddenAt = null where c.id = :id and c.hiddenAt is not null")
    int unhide(@Param("id") Long id);

    /** 좋아요·취소 때 댓글의 글을 잠근 채로 부른다(docs/37). 일괄 갱신이라 updatedAt은 바뀌지 않는다. */
    @Modifying(flushAutomatically = true)
    @Query("update Comment c set c.likeCount = c.likeCount + :delta where c.id = :id")
    void addLikeCount(@Param("id") Long id, @Param("delta") long delta);

    /**
     * 탈퇴용: 이 회원이 좋아요한 댓글의 좋아요 수를 하나씩 줄인다. 그 댓글들의 글을 모두 잠근 뒤, 좋아요를 지우기 전에 부른다.
     * 영속성 컨텍스트는 비우지 않는다(호출한 쪽이 이어서 회원을 바꾼다).
     */
    @Modifying(flushAutomatically = true)
    @Query("update Comment c set c.likeCount = c.likeCount - 1 "
            + "where c.id in (select l.comment.id from CommentLike l where l.member.id = :memberId)")
    void decrementLikeCountLikedBy(@Param("memberId") Long memberId);

    /** 글을 먼저 잠그려고, 댓글 자체는 읽지 않고 글 id만 얻는다. */
    @Query("select c.post.id from Comment c where c.id = :id")
    Optional<Long> findPostIdById(@Param("id") Long id);

    /** 신고 승인(docs/41)에서 작성자 회원을 글보다 먼저 잠그려고, 댓글은 읽지 않고 작성자 id만 얻는다. */
    @Query("select c.member.id from Comment c where c.id = :id")
    Optional<Long> findMemberIdById(@Param("id") Long id);

    /** 프로필의 댓글·답글 수(docs/53). 삭제 표시·숨긴 댓글과 숨긴 글의 댓글은 세지 않는다. */
    @Query("select count(c) from Comment c where c.member.id = :memberId and c.deletedAt is null "
            + "and c.hiddenAt is null and c.post.hiddenAt is null")
    long countVisibleByMemberId(@Param("memberId") Long memberId);

    interface ReplyCount {
        Long getParentId();

        long getCount();
    }

    @Query("select c.parent.id as parentId, count(c) as count from Comment c "
            + "where c.parent.id in :parentIds group by c.parent.id")
    List<ReplyCount> countRepliesByParentIds(@Param("parentIds") List<Long> parentIds);

    /** 부모마다 오래된 순 처음 limit개 답글의 id. 부모별 순번을 매겨 답글 수와 무관하게 한 번 훑는다(H2·PostgreSQL 공통). */
    @Query(value = "select id from (select c.id, row_number() over (partition by c.parent_id order by c.id) as rn "
            + "from comment c where c.parent_id in (:parentIds)) t where t.rn <= :limit", nativeQuery = true)
    List<Long> findFirstReplyIdsByParentIds(@Param("parentIds") List<Long> parentIds, @Param("limit") int limit);

    @Query("select c from Comment c join fetch c.member where c.id in :ids order by c.id")
    List<Comment> findAllWithMemberByIdIn(@Param("ids") List<Long> ids);
}
