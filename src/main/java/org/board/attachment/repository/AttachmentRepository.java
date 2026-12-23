package org.board.attachment.repository;

import jakarta.persistence.LockModeType;
import org.board.attachment.domain.Attachment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    /** 글의 첨부, 올린 순. */
    List<Attachment> findByPostIdOrderByIdAsc(Long postId);

    /** 회원이 올렸고 글에 붙지 않은 파일 수(docs/43). 글에서 떼어진 파일도 센다. */
    long countByUploaderIdAndPostIsNull(Long uploaderId);

    /** 회원이 올렸고 글에 붙지 않은 파일(docs/52). 위의 수와 같은 파일이다. */
    Page<Attachment> findByUploaderEmailAndPostIsNull(String email, Pageable pageable);

    /** 글에 붙이거나 지우기(docs/52) 전에 잠가, 같은 파일을 다루는 요청·고아 파일 정리와 겹치지 않게 한다. id 순으로 잠근다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Attachment a where a.id in :ids order by a.id")
    List<Attachment> findAllByIdForUpdate(Collection<Long> ids);

    /** 고아 파일 정리용. 잠근 뒤 다시 확인하므로 그 사이 글에 붙은 파일은 빠진다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Attachment a where a.post is null and a.createdAt < :cutoff order by a.id")
    List<Attachment> findOrphansForUpdate(LocalDateTime cutoff);
}
