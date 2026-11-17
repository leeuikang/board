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

    /** 회원이 좋아요한 글 id. 글을 잠글 때 항상 같은 순서(오름차순)로 잠가 동시 탈퇴끼리 교착하지 않게 한다. */
    @Query("select l.post.id from PostLike l where l.member.id = :memberId order by l.post.id")
    List<Long> findPostIdsByMemberId(@Param("memberId") Long memberId);

    /** 영속성 컨텍스트를 비우지 않는다: 호출한 쪽이 이미 읽어 둔 회원 엔티티를 이어서 수정하기 때문. */
    @Modifying(flushAutomatically = true)
    @Query("delete from PostLike l where l.member.id = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}
