package org.board.board.repository;

import jakarta.persistence.LockModeType;
import org.board.board.domain.Board;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BoardRepository extends JpaRepository<Board, Long> {

    List<Board> findAllByOrderByIdAsc();

    Optional<Board> findByCode(String code);

    /**
     * 글 작성·이동용. 공유 잠금이라 같은 게시판의 글 작성끼리는 막지 않고, 게시판 수정·삭제(쓰기 잠금)와만 줄 세운다.
     * 삭제가 먼저 끝났으면 게시판이 없고, 작성이 먼저 끝났으면 삭제가 글을 보고 409가 된다(docs/23).
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select b from Board b where b.code = :code")
    Optional<Board> findByCodeForShare(@Param("code") String code);

    /** 관리자의 게시판 수정·삭제용. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Board b where b.code = :code")
    Optional<Board> findByCodeForUpdate(@Param("code") String code);
}
