package org.board.post.repository;

import org.board.post.domain.PostLike;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface PostLikeRepository extends JpaRepository<PostLike, Long> {

    boolean existsByPostIdAndMemberId(Long postId, Long memberId);

    long countByPostId(Long postId);

    @Query("""
            select new org.board.post.repository.PostLikeCount(l.post.id, count(l))
            from PostLike l where l.post.id in :postIds group by l.post.id
            """)
    List<PostLikeCount> countByPostIds(@Param("postIds") Collection<Long> postIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PostLike l where l.post.id = :postId and l.member.id = :memberId")
    void deleteByPostIdAndMemberId(@Param("postId") Long postId, @Param("memberId") Long memberId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PostLike l where l.post.id = :postId")
    void deleteAllByPostId(@Param("postId") Long postId);
}
