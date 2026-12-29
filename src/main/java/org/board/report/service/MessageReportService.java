package org.board.report.service;

import org.board.audit.domain.AdminAuditAction;
import org.board.audit.service.AdminAuditLogService;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.message.domain.Message;
import org.board.message.repository.MessageRepository;
import org.board.notification.service.ReportProcessedNotifier;
import org.board.report.domain.MessageReport;
import org.board.report.domain.ReportReason;
import org.board.report.domain.ReportTarget;
import org.board.report.dto.ReportCreateRequest;
import org.board.report.dto.ReportedMessageResponse;
import org.board.report.repository.MessageReportRepository;
import org.board.report.repository.PendingReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/** 쪽지 신고·목록·기각과 내용 정리(docs/57). 승인은 {@link ReportResolveService}에 있다. */
@Service
@Transactional(readOnly = true)
public class MessageReportService {

    private static final Logger log = LoggerFactory.getLogger(MessageReportService.class);

    private final MessageReportRepository messageReportRepository;
    private final MessageRepository messageRepository;
    private final MemberRepository memberRepository;
    private final SecurityEventLogger securityEventLogger;
    private final AdminAuditLogService adminAuditLogService;
    private final ReportProcessedNotifier reportProcessedNotifier;
    private final Duration contentRetention;

    public MessageReportService(MessageReportRepository messageReportRepository, MessageRepository messageRepository,
                                MemberRepository memberRepository, SecurityEventLogger securityEventLogger,
                                AdminAuditLogService adminAuditLogService,
                                ReportProcessedNotifier reportProcessedNotifier,
                                @Value("${board.message-report.content-retention}") Duration contentRetention) {
        this.messageReportRepository = messageReportRepository;
        this.messageRepository = messageRepository;
        this.memberRepository = memberRepository;
        this.securityEventLogger = securityEventLogger;
        this.adminAuditLogService = adminAuditLogService;
        this.reportProcessedNotifier = reportProcessedNotifier;
        this.contentRetention = contentRetention;
    }

    /**
     * 내 받은 쪽지함에 있는 쪽지만 신고한다. 회원 → 쪽지 순서로 잠가 지우기·탈퇴와 차례로 처리된다(docs/00).
     * 받은 회원 말고는 신고할 수 없으므로, 글·댓글 신고와 달리 정지된 회원과 미인증 회원도 신고할 수 있다.
     */
    @Transactional
    public void report(String email, Long messageId, ReportCreateRequest request) {
        boolean hasDetail = request.detail() != null && !request.detail().isBlank();
        if (request.reason() == ReportReason.ETC && !hasDetail) {
            throw new BusinessException(ErrorCode.REPORT_DETAIL_REQUIRED);
        }
        Member member = memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        Message message = messageRepository.findByIdForUpdate(messageId)
                .filter(m -> m.isInReceivedBoxOf(member.getId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.MESSAGE_NOT_FOUND));
        if (messageReportRepository.existsByMessageId(messageId)) {
            throw new BusinessException(ErrorCode.ALREADY_REPORTED_MESSAGE);
        }
        messageReportRepository.save(new MessageReport(message, request.reason(),
                hasDetail ? request.detail().strip() : null));
    }

    /** 처리되지 않은 신고, 최근 신고 순. 관리자 자신이 보낸 쪽지의 신고는 보여주지 않는다(누가 신고했는지 알게 되므로). */
    public PageResponse<ReportedMessageResponse> findPending(String email, int page, int size) {
        Member admin = requireAdmin(email);
        return PageResponse.from(messageReportRepository
                .findByProcessedAtIsNullAndSenderIdNot(admin.getId(),
                        PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id")))
                .map(ReportedMessageResponse::from));
    }

    /** 문제없는 쪽지: 신고를 처리됨으로 바꾸고 신고한 회원에게 처리 완료를 알린다(docs/45). 자기가 보낸 쪽지면 404다. */
    @Transactional
    public void dismiss(String email, Long messageId) {
        Member admin = requireAdmin(email);
        MessageReport report = messageReportRepository.findByMessageIdForUpdate(messageId)
                .filter(r -> !r.isSentBy(admin.getId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.MESSAGE_NOT_FOUND));
        if (report.isProcessed()) {
            throw new BusinessException(ErrorCode.NO_PENDING_REPORTS);
        }
        report.process(LocalDateTime.now());
        securityEventLogger.messageReportsDismissed(admin.getId(), messageId);
        reportProcessedNotifier.notifyProcessed(ReportTarget.MESSAGE, List.of(PendingReport.from(report)));
        adminAuditLogService.record(admin, AdminAuditAction.MESSAGE_REPORTS_DISMISSED, messageId, "count=1");
    }

    /** 매일 한 번, 처리된 지 보관 기간이 지난 신고의 내용을 비운다. 서버가 여러 대여도 대상이 같아 결과가 같다. */
    @Scheduled(cron = "${board.message-report.cleanup-cron}")
    @Transactional
    public void clearOldContent() {
        clearOldContent(LocalDateTime.now());
    }

    @Transactional
    public int clearOldContent(LocalDateTime now) {
        int cleared = messageReportRepository.clearContentProcessedBefore(now.minus(contentRetention), now);
        if (cleared > 0) {
            log.info("처리된 지 {} 지난 쪽지 신고 {}개의 내용을 비웠습니다.", contentRetention, cleared);
        }
        return cleared;
    }

    /** 세션·토큰의 권한이 아니라 DB의 현재 역할로 확인한다(docs/13). */
    private Member requireAdmin(String email) {
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (!member.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return member;
    }
}
