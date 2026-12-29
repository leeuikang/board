package org.board.member.repository;

import jakarta.persistence.LockModeType;
import org.board.member.domain.Member;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface MemberRepository extends JpaRepository<Member, Long> {

    Optional<Member> findByEmail(String email);

    boolean existsByEmail(String email);

    /** 정지 중에 탈퇴한 회원들(docs/21). 같은 이메일로 탈퇴·재가입을 반복했다면 여럿일 수 있다. */
    List<Member> findByWithdrawnEmailHash(String withdrawnEmailHash);

    /**
     * 지금 정지 중인 회원(docs/26): 끝 시각이 없거나(영구) now보다 뒤. 탈퇴한 회원은 뺀다.
     * 끝 시각이 빠른 순, 영구 정지는 맨 뒤, 같으면 id 순.
     */
    @Query("""
            select m from Member m
            where m.suspended = true and (m.suspendedUntil is null or m.suspendedUntil > :now)
              and m.withdrawnAt is null
            order by m.suspendedUntil asc nulls last, m.id asc
            """)
    Page<Member> findSuspended(@Param("now") Instant now, Pageable pageable);

    /** {@link #findSuspended}에 이메일·닉네임 부분 일치를 더한다. 대소문자 무시, 와일드카드는 '!'로 이스케이프해서 넘긴다. */
    @Query("""
            select m from Member m
            where m.suspended = true and (m.suspendedUntil is null or m.suspendedUntil > :now)
              and m.withdrawnAt is null
              and (lower(m.email) like lower(concat('%', :q, '%')) escape '!'
                   or lower(m.nickname) like lower(concat('%', :q, '%')) escape '!')
            order by m.suspendedUntil asc nulls last, m.id asc
            """)
    Page<Member> searchSuspended(@Param("now") Instant now, @Param("q") String q, Pageable pageable);

    /**
     * 닉네임 부분 일치(docs/58), 대소문자 무시. 똑같은 것 → 앞부분이 같은 것 → 나머지 순이고, 같으면 닉네임·id 순.
     * 탈퇴한 회원·나·내가 차단한 회원은 뺀다. 나를 차단한 회원은 차단 사실이 드러나지 않게 그대로 나온다(docs/30).
     * escaped는 와일드카드를 '!'로 이스케이프한 nickname이다.
     */
    @Query("""
            select m from Member m
            where m.withdrawnAt is null and m.email <> :viewerEmail
              and lower(m.nickname) like lower(concat('%', :escaped, '%')) escape '!'
              and not exists (select 1 from MemberBlock b
                              where b.blocker.email = :viewerEmail and b.blocked.id = m.id)
            order by case when lower(m.nickname) = lower(:nickname) then 0
                          when lower(m.nickname) like lower(concat(:escaped, '%')) escape '!' then 1
                          else 2 end, m.nickname, m.id
            """)
    List<Member> searchByNickname(@Param("nickname") String nickname, @Param("escaped") String escaped,
                                  @Param("viewerEmail") String viewerEmail, Pageable pageable);

    /**
     * 회원 행을 잠그고 읽는다. 탈퇴와 닉네임·비밀번호 변경이 겹쳐도 차례로 처리되어,
     * 늦게 끝난 변경이 탈퇴 전 값으로 행 전체를 덮어써 계정을 되살리지 않게 한다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.email = :email")
    Optional<Member> findByEmailForUpdate(@Param("email") String email);

    /** 리프레시 토큰 재발급용. 토큰은 회원 id를 가리키므로 id로 잠근다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.id = :id")
    Optional<Member> findByIdForUpdate(@Param("id") Long id);
}
