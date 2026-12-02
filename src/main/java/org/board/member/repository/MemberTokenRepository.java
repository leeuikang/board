package org.board.member.repository;

import jakarta.persistence.LockModeType;
import org.board.member.domain.MemberToken;
import org.board.member.domain.MemberTokenType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface MemberTokenRepository extends JpaRepository<MemberToken, Long> {

    /**
     * 회원을 잠그기 전에 토큰의 회원 id만 읽는다. 토큰 엔티티를 영속성 컨텍스트에 올리지 않아야, 회원을 잠근 뒤
     * {@link #findByTokenHashAndType}로 다시 읽을 때 그 사이 커밋된 사용 처리를 본다(docs/28).
     */
    @Query("select t.member.id from MemberToken t where t.tokenHash = :tokenHash and t.type = :type")
    Optional<Long> findMemberIdByTokenHashAndType(@Param("tokenHash") String tokenHash,
                                                  @Param("type") MemberTokenType type);

    /** 회원을 잠근 뒤 토큰 행도 잠그고 읽는다(회원 → 토큰). 사용 처리 전에 매일 정리 작업이 지우지 못하게 한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<MemberToken> findByTokenHashAndType(String tokenHash, MemberTokenType type);

    /** 새로 요청하면 그 회원의 같은 종류 토큰을 모두 지워 이전 링크를 무효로 한다. */
    @Modifying
    @Query("delete from MemberToken t where t.member.id = :memberId and t.type = :type")
    int deleteByMemberIdAndType(@Param("memberId") Long memberId, @Param("type") MemberTokenType type);

    /** 만료됐거나 이미 쓴 토큰. 다시 쓸 수 없으므로 매일 지운다. */
    @Modifying
    @Query("delete from MemberToken t where t.expiresAt <= :now or t.usedAt is not null")
    int deleteUnusable(@Param("now") Instant now);
}
