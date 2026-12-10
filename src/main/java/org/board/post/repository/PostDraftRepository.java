package org.board.post.repository;

import org.board.post.domain.PostDraft;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PostDraftRepository extends JpaRepository<PostDraft, Long> {

    long countByMemberId(Long memberId);

    /** 남의 임시 글은 없는 것처럼 보인다(docs/35). */
    Optional<PostDraft> findByIdAndMemberEmail(Long id, String email);

    Page<PostDraft> findByMemberEmail(String email, Pageable pageable);

    /** 탈퇴(docs/08) 때 회원을 잠근 채로 부른다. */
    @Modifying(flushAutomatically = true)
    @Query("delete from PostDraft d where d.member.id = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}
