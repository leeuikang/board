package org.board.member.repository;

import org.board.member.domain.SocialAccount;
import org.board.member.domain.SocialProvider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SocialAccountRepository extends JpaRepository<SocialAccount, Long> {

    @Query("select a from SocialAccount a join fetch a.member where a.provider = :provider and a.subject = :subject")
    Optional<SocialAccount> findWithMember(@Param("provider") SocialProvider provider, @Param("subject") String subject);

    @Query("select a from SocialAccount a where a.member.email = :email order by a.id")
    List<SocialAccount> findByMemberEmail(@Param("email") String email);

    boolean existsByMemberIdAndProvider(Long memberId, SocialProvider provider);

    @Modifying
    @Query("delete from SocialAccount a where a.member.id = :memberId and a.provider = :provider")
    int deleteByMemberIdAndProvider(@Param("memberId") Long memberId, @Param("provider") SocialProvider provider);

    /** 탈퇴(docs/08)와 비밀번호 재설정(docs/28)에서 모든 연결을 끊는다. 회원을 잠근 뒤 부른다(회원 → 소셜 계정). */
    @Modifying
    @Query("delete from SocialAccount a where a.member.id = :memberId")
    int deleteByMemberId(@Param("memberId") Long memberId);
}
