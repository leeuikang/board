package org.board.comment.repository;

import org.board.comment.domain.CommentLike;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface CommentLikeRepository extends JpaRepository<CommentLike, Long> {

    boolean existsByCommentIdAndMemberId(Long commentId, Long memberId);

    /** 이 댓글들 중 로그인한 내가 좋아요를 누른 댓글의 id(docs/44). 댓글 수와 무관하게 한 번 읽는다. */
    @Query("select l.comment.id from CommentLike l where l.member.email = :email and l.comment.id in :commentIds")
    List<Long> findLikedCommentIds(@Param("email") String email, @Param("commentIds") Collection<Long> commentIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CommentLike l where l.comment.id = :commentId and l.member.id = :memberId")
    int deleteByCommentIdAndMemberId(@Param("commentId") Long commentId, @Param("memberId") Long memberId);

    /** 탈퇴용: 회원이 좋아요한 댓글이 달린 글 id. 글 좋아요의 글과 합쳐 오름차순으로 잠근다(docs/37). */
    @Query("select distinct l.comment.post.id from CommentLike l where l.member.id = :memberId")
    List<Long> findPostIdsByMemberId(@Param("memberId") Long memberId);

    /** 영속성 컨텍스트를 비우지 않는다: 호출한 쪽이 이미 읽어 둔 회원 엔티티를 이어서 수정하기 때문. */
    @Modifying(flushAutomatically = true)
    @Query("delete from CommentLike l where l.member.id = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}
