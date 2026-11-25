package org.board.report.service;

import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.report.domain.PostReport;
import org.board.report.domain.ReportReason;
import org.board.report.dto.ReportCreateRequest;
import org.board.report.dto.ReportedPostResponse;
import org.board.report.repository.PostReportRepository;
import org.board.report.repository.ReportReasonCount;
import org.board.report.repository.ReportedPostRow;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Transactional(readOnly = true)
public class ReportService {

    private final PostReportRepository reportRepository;
    private final PostRepository postRepository;
    private final MemberRepository memberRepository;
    private final SecurityEventLogger securityEventLogger;

    public ReportService(PostReportRepository reportRepository, PostRepository postRepository,
                         MemberRepository memberRepository, SecurityEventLogger securityEventLogger) {
        this.reportRepository = reportRepository;
        this.postRepository = postRepository;
        this.memberRepository = memberRepository;
        this.securityEventLogger = securityEventLogger;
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

    /** 문제없는 글: 그 글의 처리되지 않은 신고를 모두 처리됨으로 바꾼다. 글을 잠가 동시 신고·삭제와 겹치지 않게 한다. */
    @Transactional
    public void dismiss(String email, Long postId) {
        Member admin = requireAdmin(email);
        postRepository.findByIdForUpdate(postId)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
        int dismissed = reportRepository.dismissPendingByPostId(postId, LocalDateTime.now());
        securityEventLogger.reportsDismissed(admin.getId(), postId, dismissed);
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
