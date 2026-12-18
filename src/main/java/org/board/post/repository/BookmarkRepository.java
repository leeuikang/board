package org.board.post.repository;

import org.board.post.domain.Bookmark;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookmarkRepository extends JpaRepository<Bookmark, Long> {

    boolean existsByPostIdAndMemberId(Long postId, Long memberId);

    /** 로그인한 내가 이 글을 스크랩했는지(docs/44). */
    boolean existsByPostIdAndMemberEmail(Long postId, String email);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Bookmark b where b.post.id = :postId and b.member.id = :memberId")
    int deleteByPostIdAndMemberId(@Param("postId") Long postId, @Param("memberId") Long memberId);

    /** 내 스크랩 목록. 글과 글 작성자를 함께 읽어 글마다 따로 조회하지 않는다. 신고로 숨긴 글은 빠진다(docs/33). */
    @EntityGraph(attributePaths = {"post", "post.member", "post.board"})
    Page<Bookmark> findByMemberIdAndPostHiddenAtIsNull(Long memberId, Pageable pageable);

    /** 탈퇴용. 영속성 컨텍스트를 비우지 않는다: 호출한 쪽이 이미 읽어 둔 회원 엔티티를 이어서 수정하기 때문. */
    @Modifying(flushAutomatically = true)
    @Query("delete from Bookmark b where b.member.id = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}
