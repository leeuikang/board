package org.board.member.repository;

import org.board.member.domain.MemberFollow;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface MemberFollowRepository extends JpaRepository<MemberFollow, Long> {

    boolean existsByFollowerIdAndFollowedId(Long followerId, Long followedId);

    /** 프로필의 followed(docs/60). */
    boolean existsByFollowerEmailAndFollowedId(String followerEmail, Long followedId);

    long countByFollowerId(Long followerId);

    /** 프로필의 팔로워 수(docs/60). */
    long countByFollowedId(Long followedId);

    /** 취소와 차단(docs/30)용. 이미 읽어 둔 회원 엔티티를 이어서 쓰므로 영속성 컨텍스트를 비우지 않는다. */
    @Modifying(flushAutomatically = true)
    @Query("delete from MemberFollow f where f.follower.id = :followerId and f.followed.id = :followedId")
    void deleteByFollowerIdAndFollowedId(@Param("followerId") Long followerId, @Param("followedId") Long followedId);

    /** 내 팔로우 목록. 팔로우한 회원을 함께 읽는다. 팔로우와 탈퇴가 겹쳐 남은 행은 뺀다. */
    @EntityGraph(attributePaths = "followed")
    @Query("select f from MemberFollow f where f.follower.id = :followerId and f.followed.withdrawnAt is null")
    Page<MemberFollow> findByFollowerId(@Param("followerId") Long followerId, Pageable pageable);

    /**
     * 탈퇴용. 그 회원이 한 팔로우와 그 회원을 대상으로 한 팔로우를 모두 id 순으로 잠근다. 서로 팔로우한 두 회원이
     * 동시에 탈퇴해도 아래 삭제가 교착하지 않게 한다(쪽지와 같음, docs/55).
     */
    @Query(value = "select id from member_follow where follower_id = :memberId or followed_id = :memberId "
            + "order by id for update", nativeQuery = true)
    List<Long> lockAllByMemberId(@Param("memberId") Long memberId);

    /** 탈퇴용. lockAllByMemberId 다음에 부른다. 이미 읽어 둔 회원 엔티티를 이어서 쓰므로 비우지 않는다. */
    @Modifying(flushAutomatically = true)
    @Query("delete from MemberFollow f where f.follower.id = :memberId or f.followed.id = :memberId")
    void deleteAllByMemberId(@Param("memberId") Long memberId);
}
