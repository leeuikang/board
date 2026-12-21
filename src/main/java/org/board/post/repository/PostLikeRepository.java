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

    /** 로그인한 내가 이 글에 좋아요를 눌렀는지(docs/44). */
    boolean existsByPostIdAndMemberEmail(Long postId, String email);

    /** 이 글들 중 로그인한 내가 좋아요를 누른 글의 id(docs/46). 글 수와 무관하게 한 번 읽는다. */
    @Query("select l.post.id from PostLike l where l.member.email = :email and l.post.id in :postIds")
    List<Long> findLikedPostIds(@Param("email") String email, @Param("postIds") Collection<Long> postIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PostLike l where l.post.id = :postId and l.member.id = :memberId")
    int deleteByPostIdAndMemberId(@Param("postId") Long postId, @Param("memberId") Long memberId);

    /** 회원이 좋아요한 글 id. 글을 잠글 때 항상 같은 순서(오름차순)로 잠가 동시 탈퇴끼리 교착하지 않게 한다. */
    @Query("select l.post.id from PostLike l where l.member.id = :memberId order by l.post.id")
    List<Long> findPostIdsByMemberId(@Param("memberId") Long memberId);

    /** 영속성 컨텍스트를 비우지 않는다: 호출한 쪽이 이미 읽어 둔 회원 엔티티를 이어서 수정하기 때문. */
    @Modifying(flushAutomatically = true)
    @Query("delete from PostLike l where l.member.id = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}
