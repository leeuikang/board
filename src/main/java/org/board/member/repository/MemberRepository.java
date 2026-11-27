package org.board.member.repository;

import jakarta.persistence.LockModeType;
import org.board.member.domain.Member;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MemberRepository extends JpaRepository<Member, Long> {

    Optional<Member> findByEmail(String email);

    boolean existsByEmail(String email);

    /** 정지 중에 탈퇴한 회원들(docs/21). 같은 이메일로 탈퇴·재가입을 반복했다면 여럿일 수 있다. */
    List<Member> findByWithdrawnEmailHash(String withdrawnEmailHash);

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
