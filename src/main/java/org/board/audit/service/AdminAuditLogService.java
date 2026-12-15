package org.board.audit.service;

import org.board.audit.domain.AdminAuditAction;
import org.board.audit.domain.AdminAuditLog;
import org.board.audit.dto.AdminAuditLogResponse;
import org.board.audit.repository.AdminAuditLogRepository;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;

/** 관리자 작업 기록(docs/40): 남기기, 조회, 보관 기간 정리. */
@Service
@Transactional(readOnly = true)
public class AdminAuditLogService {

    private static final Logger log = LoggerFactory.getLogger(AdminAuditLogService.class);

    private final AdminAuditLogRepository adminAuditLogRepository;
    private final MemberRepository memberRepository;
    private final Duration retention;

    public AdminAuditLogService(AdminAuditLogRepository adminAuditLogRepository, MemberRepository memberRepository,
                                @Value("${board.admin-audit-log.retention}") Duration retention) {
        this.adminAuditLogRepository = adminAuditLogRepository;
        this.memberRepository = memberRepository;
        this.retention = retention;
    }

    /**
     * 작업과 같은 트랜잭션에서 남긴다(없으면 예외). 작업이 되돌려지면 기록도 남지 않고, 기록이 실패하면 작업도 실패한다.
     * 새로 잠그는 행은 없다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Member admin, AdminAuditAction action, Long targetId, String detail) {
        adminAuditLogRepository.save(new AdminAuditLog(admin, action, targetId.toString(), detail));
    }

    /** 게시판처럼 코드로 가리키는 대상. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Member admin, AdminAuditAction action, String targetId, String detail) {
        adminAuditLogRepository.save(new AdminAuditLog(admin, action, targetId, detail));
    }

    /** 최신순. adminId·action이 null이면 거르지 않는다. 조회라 잠그지 않는다. */
    public PageResponse<AdminAuditLogResponse> findAll(String adminEmail, Long adminId, AdminAuditAction action,
                                                       int page, int size) {
        Member member = memberRepository.findByEmail(adminEmail)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (!member.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        Page<AdminAuditLog> logs;
        if (adminId == null) {
            logs = action == null ? adminAuditLogRepository.findAll(pageable)
                    : adminAuditLogRepository.findByAction(action, pageable);
        } else {
            logs = action == null ? adminAuditLogRepository.findByAdminId(adminId, pageable)
                    : adminAuditLogRepository.findByAdminIdAndAction(adminId, action, pageable);
        }
        return PageResponse.from(logs.map(AdminAuditLogResponse::from));
    }

    /** 매일 한 번, 보관 기간이 지난 기록을 지운다. 서버가 여러 대여도 지울 대상이 같아 결과가 같다. */
    @Scheduled(cron = "${board.admin-audit-log.cleanup-cron}")
    @Transactional
    public void deleteOld() {
        deleteOld(LocalDateTime.now());
    }

    @Transactional
    public int deleteOld(LocalDateTime now) {
        int deleted = adminAuditLogRepository.deleteCreatedBefore(now.minus(retention));
        if (deleted > 0) {
            log.info("남긴 지 {} 지난 관리자 작업 기록 {}개를 지웠습니다.", retention, deleted);
        }
        return deleted;
    }
}
