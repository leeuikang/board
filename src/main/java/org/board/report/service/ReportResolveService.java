package org.board.report.service;

import org.board.audit.domain.AdminAuditAction;
import org.board.audit.service.AdminAuditLogService;
import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.comment.service.CommentService;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.MemberService;
import org.board.member.service.SecurityEventLogger;
import org.board.notification.service.ReportProcessedNotifier;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.post.service.PostService;
import org.board.report.domain.MessageReport;
import org.board.report.domain.ReportTarget;
import org.board.report.dto.ReportResolveRequest;
import org.board.report.dto.ReportResolveResponse;
import org.board.report.dto.ReportResolveResponse.Suspension;
import org.board.report.repository.CommentReportRepository;
import org.board.report.repository.MessageReportRepository;
import org.board.report.repository.PendingReport;
import org.board.report.repository.PostReportRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 신고 승인(docs/41): 글·댓글을 지우고, suspendDays가 있으면 작성자를 정지하고, 작업 기록에 남기고, 신고한 회원에게
 * 처리 완료를 알린다(docs/45). 모두 한 트랜잭션이다.
 * 정지할 때는 작성자 회원을 먼저 잠그고 글을 잠근다(회원 → 글, docs/10).
 * 쪽지 신고(docs/57)는 쪽지를 지우지 않고, 글 대신 신고 행을 잠근다.
 */
@Service
@Transactional(readOnly = true)
public class ReportResolveService {

    private final PostReportRepository postReportRepository;
    private final CommentReportRepository commentReportRepository;
    private final MessageReportRepository messageReportRepository;
    private final PostRepository postRepository;
    private final CommentRepository commentRepository;
    private final MemberRepository memberRepository;
    private final PostService postService;
    private final CommentService commentService;
    private final MemberService memberService;
    private final SecurityEventLogger securityEventLogger;
    private final AdminAuditLogService adminAuditLogService;
    private final ReportProcessedNotifier reportProcessedNotifier;

    public ReportResolveService(PostReportRepository postReportRepository,
                                CommentReportRepository commentReportRepository,
                                MessageReportRepository messageReportRepository, PostRepository postRepository,
                                CommentRepository commentRepository, MemberRepository memberRepository,
                                PostService postService, CommentService commentService, MemberService memberService,
                                SecurityEventLogger securityEventLogger, AdminAuditLogService adminAuditLogService,
                                ReportProcessedNotifier reportProcessedNotifier) {
        this.postReportRepository = postReportRepository;
        this.commentReportRepository = commentReportRepository;
        this.messageReportRepository = messageReportRepository;
        this.postRepository = postRepository;
        this.commentRepository = commentRepository;
        this.memberRepository = memberRepository;
        this.postService = postService;
        this.commentService = commentService;
        this.memberService = memberService;
        this.securityEventLogger = securityEventLogger;
        this.adminAuditLogService = adminAuditLogService;
        this.reportProcessedNotifier = reportProcessedNotifier;
    }

    @Transactional
    public ReportResolveResponse resolve(String email, Long postId, ReportResolveRequest request) {
        Member admin = requireAdmin(email);
        checkSuspension(request);
        Member author = null;
        if (request.suspendDays() != null) {
            Long authorId = postRepository.findMemberIdById(postId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
            author = memberRepository.findByIdForUpdate(authorId).orElseThrow(); // 회원 행은 탈퇴해도 남는다
        }
        // 잠금을 기다리는 동안 지워졌으면 늦게 온 요청이라 404다(docs/01)
        Post post = postRepository.findByIdForUpdate(postId)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
        // 신고는 글과 함께 지워지므로 처리 완료 알림(docs/45)에 쓸 신고를 먼저 읽는다
        List<PendingReport> pending = postReportRepository.findPendingByPostId(postId);
        long count = pending.size();
        if (count == 0) {
            throw new BusinessException(ErrorCode.NO_PENDING_REPORTS);
        }
        ReportResolveResponse result = suspendAuthor(admin, author, request, count);
        postService.remove(post); // 관리자 삭제와 같다. 신고 행도 FK의 ON DELETE CASCADE로 함께 지워진다
        securityEventLogger.reportsResolved(admin.getId(), postId, count);
        reportProcessedNotifier.notifyProcessed(ReportTarget.POST, pending);
        adminAuditLogService.record(admin, AdminAuditAction.POST_REPORTS_RESOLVED, postId, auditDetail(result));
        return result;
    }

    @Transactional
    public ReportResolveResponse resolveComment(String email, Long commentId, ReportResolveRequest request) {
        Member admin = requireAdmin(email);
        checkSuspension(request);
        Member author = null;
        if (request.suspendDays() != null) {
            Long authorId = commentRepository.findMemberIdById(commentId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
            author = memberRepository.findByIdForUpdate(authorId).orElseThrow(); // 회원 행은 탈퇴해도 남는다
        }
        Long postId = commentRepository.findPostIdById(commentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
        if (postRepository.findByIdForUpdate(postId).isEmpty()) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        // 글을 잠근 뒤에 읽어, 기다리는 동안 지워지거나 삭제 표시된 댓글은 404가 된다(신고와 같음, docs/17)
        Comment comment = commentRepository.findById(commentId)
                .filter(c -> !c.isDeleted())
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
        List<PendingReport> pending = commentReportRepository.findPendingByCommentId(commentId); // docs/45
        long count = pending.size();
        if (count == 0) {
            throw new BusinessException(ErrorCode.NO_PENDING_REPORTS);
        }
        ReportResolveResponse result = suspendAuthor(admin, author, request, count);
        commentService.remove(comment); // 관리자 삭제와 같다: 답글이 있으면 삭제 표시하고 신고는 처리됨(docs/15·17)
        securityEventLogger.commentReportsResolved(admin.getId(), commentId, count);
        reportProcessedNotifier.notifyProcessed(ReportTarget.COMMENT, pending);
        adminAuditLogService.record(admin, AdminAuditAction.COMMENT_REPORTS_RESOLVED, commentId,
                auditDetail(result));
        return result;
    }

    /** 쪽지는 공개된 내용이 아니라 지우지 않는다. 신고를 처리됨으로 바꾸고, suspendDays가 있으면 보낸 회원을 정지한다(docs/57). */
    @Transactional
    public ReportResolveResponse resolveMessage(String email, Long messageId, ReportResolveRequest request) {
        Member admin = requireAdmin(email);
        checkSuspension(request);
        Member sender = null;
        if (request.suspendDays() != null) {
            Long senderId = messageReportRepository.findSenderIdByMessageId(messageId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.MESSAGE_NOT_FOUND));
            sender = memberRepository.findByIdForUpdate(senderId).orElseThrow(); // 회원 행은 탈퇴해도 남는다
        }
        MessageReport report = messageReportRepository.findByMessageIdForUpdate(messageId)
                .filter(r -> !r.isSentBy(admin.getId())) // 자기가 보낸 쪽지의 신고는 없는 것처럼 404
                .orElseThrow(() -> new BusinessException(ErrorCode.MESSAGE_NOT_FOUND));
        if (report.isProcessed()) {
            throw new BusinessException(ErrorCode.NO_PENDING_REPORTS);
        }
        ReportResolveResponse result = suspendAuthor(admin, sender, request, 1);
        report.process(LocalDateTime.now());
        securityEventLogger.messageReportsResolved(admin.getId(), messageId);
        reportProcessedNotifier.notifyProcessed(ReportTarget.MESSAGE, List.of(PendingReport.from(report)));
        adminAuditLogService.record(admin, AdminAuditAction.MESSAGE_REPORTS_RESOLVED, messageId, auditDetail(result));
        return result;
    }

    /** suspendDays와 reason은 함께 보낸다. 관리자 확인 뒤에 본다(docs/41의 검증 순서). */
    private static void checkSuspension(ReportResolveRequest request) {
        boolean hasReason = request.reason() != null && !request.reason().isBlank();
        if (request.suspendDays() != null && !hasReason) {
            throw new BusinessException(ErrorCode.SUSPEND_REASON_REQUIRED);
        }
        if (request.suspendDays() == null && hasReason) {
            throw new BusinessException(ErrorCode.SUSPEND_DAYS_REQUIRED);
        }
    }

    /**
     * suspendDays가 있으면 작성자를 정지하고 결과를 돌려준다. 탈퇴한 작성자는 건너뛴다.
     * 이미 같거나 더 긴 정지(영구 포함) 중이면 줄이지 않고 그대로 둔다(KEPT, docs/41).
     * 관리자 작성자는 403(docs/21). author는 suspendDays가 있을 때 잠근 작성자다.
     */
    private ReportResolveResponse suspendAuthor(Member admin, Member author, ReportResolveRequest request, long count) {
        if (request.suspendDays() == null) {
            return new ReportResolveResponse(count, Suspension.NONE, null);
        }
        if (author.isWithdrawn()) {
            return new ReportResolveResponse(count, Suspension.SKIPPED_WITHDRAWN, null);
        }
        if (author.isSuspended()) {
            Instant current = author.getSuspendedUntil();
            if (current == null || !current.isBefore(Instant.now().plus(Duration.ofDays(request.suspendDays())))) {
                return new ReportResolveResponse(count, Suspension.KEPT, current);
            }
        }
        Instant until = memberService.applySuspension(admin, author, request.suspendDays(), request.reason());
        return new ReportResolveResponse(count, Suspension.APPLIED, until);
    }

    /**
     * 작업 기록(docs/40)의 detail: {@code count=승인한 신고 수}, 정지했으면 {@code , until=끝 시각},
     * 기존 정지를 그대로 두었으면 {@code , kept=기존 끝 시각 또는 PERMANENT}. 시각은 초 단위로 자른다.
     */
    private static String auditDetail(ReportResolveResponse result) {
        String detail = "count=" + result.resolvedCount();
        return switch (result.suspension()) {
            case NONE, SKIPPED_WITHDRAWN -> detail;
            case APPLIED -> detail + ", until=" + result.suspendedUntil().truncatedTo(ChronoUnit.SECONDS);
            case KEPT -> detail + ", kept=" + (result.suspendedUntil() == null ? "PERMANENT"
                    : result.suspendedUntil().truncatedTo(ChronoUnit.SECONDS));
        };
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
