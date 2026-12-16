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
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.report.dto.ReportResolveRequest;
import org.board.report.repository.CommentReportRepository;
import org.board.report.repository.PostReportRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * 신고 승인(docs/41): 글·댓글을 지우고, suspendDays가 있으면 작성자를 정지하고, 작업 기록에 남긴다. 모두 한 트랜잭션이다.
 * 정지할 때는 작성자 회원을 먼저 잠그고 글을 잠근다(회원 → 글, docs/10).
 */
@Service
@Transactional(readOnly = true)
public class ReportResolveService {

    private final PostReportRepository postReportRepository;
    private final CommentReportRepository commentReportRepository;
    private final PostRepository postRepository;
    private final CommentRepository commentRepository;
    private final MemberRepository memberRepository;
    private final CommentService commentService;
    private final MemberService memberService;
    private final SecurityEventLogger securityEventLogger;
    private final AdminAuditLogService adminAuditLogService;

    public ReportResolveService(PostReportRepository postReportRepository,
                                CommentReportRepository commentReportRepository, PostRepository postRepository,
                                CommentRepository commentRepository, MemberRepository memberRepository,
                                CommentService commentService, MemberService memberService,
                                SecurityEventLogger securityEventLogger, AdminAuditLogService adminAuditLogService) {
        this.postReportRepository = postReportRepository;
        this.commentReportRepository = commentReportRepository;
        this.postRepository = postRepository;
        this.commentRepository = commentRepository;
        this.memberRepository = memberRepository;
        this.commentService = commentService;
        this.memberService = memberService;
        this.securityEventLogger = securityEventLogger;
        this.adminAuditLogService = adminAuditLogService;
    }

    @Transactional
    public void resolve(String email, Long postId, ReportResolveRequest request) {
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
        long count = postReportRepository.countByPostIdAndDismissedAtIsNull(postId);
        if (count == 0) {
            throw new BusinessException(ErrorCode.NO_PENDING_REPORTS);
        }
        Instant until = suspendAuthor(admin, author, request);
        postRepository.delete(post); // 신고 행도 FK의 ON DELETE CASCADE로 함께 지워진다
        securityEventLogger.reportsResolved(admin.getId(), postId, count);
        adminAuditLogService.record(admin, AdminAuditAction.POST_REPORTS_RESOLVED, postId, resolvedDetail(count, until));
    }

    @Transactional
    public void resolveComment(String email, Long commentId, ReportResolveRequest request) {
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
        long count = commentReportRepository.countByCommentIdAndDismissedAtIsNull(commentId);
        if (count == 0) {
            throw new BusinessException(ErrorCode.NO_PENDING_REPORTS);
        }
        Instant until = suspendAuthor(admin, author, request);
        commentService.remove(comment); // 관리자 삭제와 같다: 답글이 있으면 삭제 표시하고 신고는 처리됨(docs/15·17)
        securityEventLogger.commentReportsResolved(admin.getId(), commentId, count);
        adminAuditLogService.record(admin, AdminAuditAction.COMMENT_REPORTS_RESOLVED, commentId,
                resolvedDetail(count, until));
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

    /** 정지하지 않거나 탈퇴한 작성자면 건너뛰고 null. 관리자 작성자는 403(docs/21). */
    private Instant suspendAuthor(Member admin, Member author, ReportResolveRequest request) {
        if (author == null || author.isWithdrawn()) {
            return null;
        }
        return memberService.applySuspension(admin, author, request.suspendDays(), request.reason());
    }

    /** 작업 기록(docs/40)의 detail: 승인한 신고 수, 정지했으면 초 단위 끝 시각. */
    private static String resolvedDetail(long count, Instant until) {
        return "count=" + count + (until == null ? "" : ", until=" + until.truncatedTo(ChronoUnit.SECONDS));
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
