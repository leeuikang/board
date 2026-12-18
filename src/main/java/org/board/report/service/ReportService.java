package org.board.report.service;

import org.board.audit.domain.AdminAuditAction;
import org.board.audit.service.AdminAuditLogService;
import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.notification.service.ReportProcessedNotifier;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.report.domain.CommentReport;
import org.board.report.domain.PostReport;
import org.board.report.domain.ReportReason;
import org.board.report.domain.ReportTarget;
import org.board.report.dto.ReportCreateRequest;
import org.board.report.dto.ReportedCommentResponse;
import org.board.report.dto.ReportedPostResponse;
import org.board.report.repository.CommentReportReasonCount;
import org.board.report.repository.CommentReportRepository;
import org.board.report.repository.PendingReport;
import org.board.report.repository.PostReportRepository;
import org.board.report.repository.ReportReasonCount;
import org.board.report.repository.ReportedCommentRow;
import org.board.report.repository.ReportedPostRow;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Transactional(readOnly = true)
public class ReportService {

    private final PostReportRepository reportRepository;
    private final CommentReportRepository commentReportRepository;
    private final CommentRepository commentRepository;
    private final PostRepository postRepository;
    private final MemberRepository memberRepository;
    private final SecurityEventLogger securityEventLogger;
    private final AdminAuditLogService adminAuditLogService;
    private final ReportProcessedNotifier reportProcessedNotifier;
    private final int autoHideThreshold;
    private final Duration autoHideMinMemberAge;

    public ReportService(PostReportRepository reportRepository, CommentReportRepository commentReportRepository,
                         CommentRepository commentRepository, PostRepository postRepository,
                         MemberRepository memberRepository, SecurityEventLogger securityEventLogger,
                         AdminAuditLogService adminAuditLogService, ReportProcessedNotifier reportProcessedNotifier,
                         @Value("${board.report.auto-hide-threshold}") int autoHideThreshold,
                         @Value("${board.report.auto-hide-min-member-age}") Duration autoHideMinMemberAge) {
        this.reportRepository = reportRepository;
        this.commentReportRepository = commentReportRepository;
        this.commentRepository = commentRepository;
        this.postRepository = postRepository;
        this.memberRepository = memberRepository;
        this.securityEventLogger = securityEventLogger;
        this.adminAuditLogService = adminAuditLogService;
        this.reportProcessedNotifier = reportProcessedNotifier;
        this.autoHideThreshold = autoHideThreshold;
        this.autoHideMinMemberAge = autoHideMinMemberAge;
    }

    /**
     * 회원을 가리키는 행을 만드는 쓰기이므로 좋아요처럼 회원 → 글 순서로 잠근다(docs/10).
     * 탈퇴가 끝나길 기다린 요청은 회원을 찾지 못해 401이 되고, 글 잠금으로 같은 회원의 동시 신고도 한 번만 저장된다.
     */
    @Transactional
    public void report(String email, Long postId, ReportCreateRequest request) {
        if (request.reason() == ReportReason.ETC && (request.detail() == null || request.detail().isBlank())) {
            throw new BusinessException(ErrorCode.REPORT_DETAIL_REQUIRED);
        }
        Member member = memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        member.checkCanWrite(); // 정지 중이면 신고도 403(docs/21)
        member.checkEmailVerified(); // 미인증이면 신고도 403(docs/29)
        Post post = postRepository.findByIdForUpdate(postId)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
        if (post.isWrittenBy(email)) {
            throw new BusinessException(ErrorCode.CANNOT_REPORT_OWN_POST);
        }
        if (reportRepository.existsByPostIdAndMemberId(postId, member.getId())) {
            throw new BusinessException(ErrorCode.ALREADY_REPORTED);
        }
        String detail = request.detail() == null || request.detail().isBlank() ? null : request.detail().strip();
        reportRepository.save(new PostReport(post, member, request.reason(), detail));
        hideIfReachedThreshold(post);
    }

    /**
     * 자동 숨김(docs/33). 처리되지 않은 신고 중 가입한 지 기준 기간이 지난 회원의 신고가 기준 수에 이르면 숨긴다.
     * 관리자의 글은 숨기지 않는다. 글을 잠근 채라 동시 신고가 몰려도 차례로 세고, 숨김 시각은 한 번만 채워진다.
     */
    private void hideIfReachedThreshold(Post post) {
        if (post.isHidden() || post.getMember().isAdmin()) {
            return;
        }
        long count = reportRepository.countPendingByMembersJoinedBefore(post.getId(), joinedBefore());
        if (count >= autoHideThreshold && postRepository.hide(post.getId(), LocalDateTime.now()) > 0) {
            securityEventLogger.postAutoHidden(post.getId(), count);
        }
    }

    /** 처리되지 않은 신고가 있는 글을 글 단위로, 가장 최근 신고 순으로 보여준다. */
    public PageResponse<ReportedPostResponse> findPending(String email, int page, int size) {
        requireAdmin(email);
        Page<ReportedPostRow> rows = reportRepository.findPendingGroupedByPost(PageRequest.of(page, size));
        List<Long> postIds = rows.getContent().stream().map(ReportedPostRow::postId).toList();
        Map<Long, Map<ReportReason, Long>> reasonCounts = new HashMap<>();
        if (!postIds.isEmpty()) {
            for (ReportReasonCount c : reportRepository.countPendingByReason(postIds)) {
                reasonCounts.computeIfAbsent(c.postId(), id -> zeroCounts()).put(c.reason(), c.count());
            }
        }
        return PageResponse.from(rows.map(row ->
                ReportedPostResponse.from(row, reasonCounts.getOrDefault(row.postId(), zeroCounts()))));
    }

    /**
     * 문제없는 글: 그 글의 처리되지 않은 신고를 모두 처리됨으로 바꾸고, 신고로 숨겼으면 다시 보이게 한다(docs/33).
     * 신고한 회원에게 처리 완료를 알린다(docs/45).
     * 글을 잠가 동시 신고·삭제와 겹치지 않게 한다.
     */
    @Transactional
    public void dismiss(String email, Long postId) {
        Member admin = requireAdmin(email);
        postRepository.findByIdForUpdate(postId)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
        List<PendingReport> pending = reportRepository.findPendingByPostId(postId); // 처리 완료 알림용(docs/45)
        int dismissed = reportRepository.dismissPendingByPostId(postId, LocalDateTime.now());
        securityEventLogger.reportsDismissed(admin.getId(), postId, dismissed);
        boolean unhidden = postRepository.unhide(postId) > 0;
        if (unhidden) {
            securityEventLogger.postUnhidden(admin.getId(), postId);
        }
        reportProcessedNotifier.notifyProcessed(ReportTarget.POST, pending);
        adminAuditLogService.record(admin, AdminAuditAction.POST_REPORTS_DISMISSED, postId,
                dismissedDetail(dismissed, unhidden));
    }

    /**
     * 댓글 신고(docs/17). 글 신고와 같이 회원 → 글 순서로 잠근다. 댓글은 글을 잠근 뒤에 읽어, 기다리는 동안
     * 지워지거나 삭제 표시된 댓글은 404가 된다.
     */
    @Transactional
    public void reportComment(String email, Long commentId, ReportCreateRequest request) {
        if (request.reason() == ReportReason.ETC && (request.detail() == null || request.detail().isBlank())) {
            throw new BusinessException(ErrorCode.REPORT_DETAIL_REQUIRED);
        }
        Member member = memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        member.checkCanWrite(); // 정지 중이면 신고도 403(docs/21)
        member.checkEmailVerified(); // 미인증이면 신고도 403(docs/29)
        lockPostOf(commentId);
        Comment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
        if (comment.isDeleted()) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        if (comment.isWrittenBy(email)) {
            throw new BusinessException(ErrorCode.CANNOT_REPORT_OWN_COMMENT);
        }
        if (commentReportRepository.existsByCommentIdAndMemberId(commentId, member.getId())) {
            throw new BusinessException(ErrorCode.ALREADY_REPORTED_COMMENT);
        }
        String detail = request.detail() == null || request.detail().isBlank() ? null : request.detail().strip();
        commentReportRepository.save(new CommentReport(comment, member, request.reason(), detail));
        hideIfReachedThreshold(comment);
    }

    /** 댓글 자동 숨김(docs/33). 글과 같은 규칙이고, 댓글이 달린 글을 잠근 채 부른다. */
    private void hideIfReachedThreshold(Comment comment) {
        if (comment.isHidden() || comment.getMember().isAdmin()) {
            return;
        }
        long count = commentReportRepository.countPendingByMembersJoinedBefore(comment.getId(), joinedBefore());
        if (count >= autoHideThreshold && commentRepository.hide(comment.getId(), LocalDateTime.now()) > 0) {
            securityEventLogger.commentAutoHidden(comment.getId(), count);
        }
    }

    /** 이 시각 이전에 가입한 회원의 신고만 센다(docs/33). 새로 만든 계정을 몰아 숨기기 어렵게 한다. */
    private LocalDateTime joinedBefore() {
        return LocalDateTime.now().minus(autoHideMinMemberAge);
    }

    /** 처리되지 않은 신고가 있는 댓글을 댓글 단위로, 가장 최근 신고 순으로 보여준다. */
    public PageResponse<ReportedCommentResponse> findPendingComments(String email, int page, int size) {
        requireAdmin(email);
        Page<ReportedCommentRow> rows = commentReportRepository.findPendingGroupedByComment(PageRequest.of(page, size));
        List<Long> commentIds = rows.getContent().stream().map(ReportedCommentRow::commentId).toList();
        Map<Long, Map<ReportReason, Long>> reasonCounts = new HashMap<>();
        if (!commentIds.isEmpty()) {
            for (CommentReportReasonCount c : commentReportRepository.countPendingByReason(commentIds)) {
                reasonCounts.computeIfAbsent(c.commentId(), id -> zeroCounts()).put(c.reason(), c.count());
            }
        }
        return PageResponse.from(rows.map(row ->
                ReportedCommentResponse.from(row, reasonCounts.getOrDefault(row.commentId(), zeroCounts()))));
    }

    /**
     * 문제없는 댓글: 처리되지 않은 신고를 모두 처리됨으로 바꾸고, 신고로 숨겼으면 다시 보이게 한다(docs/33).
     * 신고한 회원에게 처리 완료를 알린다(docs/45).
     * 글을 잠가 동시 신고·삭제와 겹치지 않게 한다.
     */
    @Transactional
    public void dismissComment(String email, Long commentId) {
        Member admin = requireAdmin(email);
        lockPostOf(commentId);
        // 삭제 표시된 댓글은 신고·승인처럼 404다. 지울 때 신고는 이미 처리됐으므로 기각할 것이 없다(docs/41)
        if (commentRepository.findById(commentId).filter(c -> !c.isDeleted()).isEmpty()) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        List<PendingReport> pending = commentReportRepository.findPendingByCommentId(commentId); // docs/45
        int dismissed = commentReportRepository.dismissPendingByCommentId(commentId, LocalDateTime.now());
        securityEventLogger.commentReportsDismissed(admin.getId(), commentId, dismissed);
        boolean unhidden = commentRepository.unhide(commentId) > 0;
        if (unhidden) {
            securityEventLogger.commentUnhidden(admin.getId(), commentId);
        }
        reportProcessedNotifier.notifyProcessed(ReportTarget.COMMENT, pending);
        adminAuditLogService.record(admin, AdminAuditAction.COMMENT_REPORTS_DISMISSED, commentId,
                dismissedDetail(dismissed, unhidden));
    }

    /** 작업 기록(docs/40)의 detail: 기각한 신고 수, 신고로 숨긴 것을 풀었으면 unhidden. */
    private static String dismissedDetail(int dismissed, boolean unhidden) {
        return "count=" + dismissed + (unhidden ? ", unhidden" : "");
    }

    /** 댓글이 달린 글을 잠근다. 댓글이나 글이 없으면 404다. */
    private void lockPostOf(Long commentId) {
        Long postId = commentRepository.findPostIdById(commentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
        if (postRepository.findByIdForUpdate(postId).isEmpty()) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
    }

    /** 세션·토큰의 권한이 아니라 DB의 현재 역할로 확인한다. 역할을 빼면 다음 요청부터 403이다(docs/13). */
    private Member requireAdmin(String email) {
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (!member.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return member;
    }

    /** 사유가 없는 것도 0으로 넣어 응답 모양을 항상 같게 한다. */
    private static Map<ReportReason, Long> zeroCounts() {
        Map<ReportReason, Long> counts = new EnumMap<>(ReportReason.class);
        for (ReportReason reason : ReportReason.values()) {
            counts.put(reason, 0L);
        }
        return counts;
    }
}
