package org.board.audit.repository;

import org.board.audit.domain.AdminAuditAction;
import org.board.audit.domain.AdminAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLog, Long> {

    // 작업 기록 목록(docs/40). 관리자를 함께 읽어 행마다 따로 조회하지 않는다. 필터 조합마다 메서드를 나눠
    // 'null이면 거르지 않음' 조건(타입을 알 수 없는 null 매개변수)을 쓰지 않는다.
    @Override
    @EntityGraph(attributePaths = "admin")
    Page<AdminAuditLog> findAll(Pageable pageable);

    @EntityGraph(attributePaths = "admin")
    Page<AdminAuditLog> findByAdminId(Long adminId, Pageable pageable);

    @EntityGraph(attributePaths = "admin")
    Page<AdminAuditLog> findByAction(AdminAuditAction action, Pageable pageable);

    @EntityGraph(attributePaths = "admin")
    Page<AdminAuditLog> findByAdminIdAndAction(Long adminId, AdminAuditAction action, Pageable pageable);

    /** 보관 기간 정리. 기준 시각 전에 남긴 기록을 한 번에 지운다. */
    @Modifying
    @Query("delete from AdminAuditLog l where l.createdAt < :cutoff")
    int deleteCreatedBefore(@Param("cutoff") LocalDateTime cutoff);
}
