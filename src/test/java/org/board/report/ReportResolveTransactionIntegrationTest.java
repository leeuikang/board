package org.board.report;

import org.board.audit.domain.AdminAuditAction;
import org.board.audit.domain.AdminAuditLog;
import org.board.audit.repository.AdminAuditLogRepository;
import org.board.board.repository.BoardRepository;
import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.member.domain.Member;
import org.board.member.domain.Role;
import org.board.member.repository.MemberRepository;
import org.board.notification.repository.NotificationRepository;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.report.domain.CommentReport;
import org.board.report.domain.PostReport;
import org.board.report.domain.ReportReason;
import org.board.report.dto.ReportResolveRequest;
import org.board.report.repository.CommentReportRepository;
import org.board.report.repository.PostReportRepository;
import org.board.report.service.ReportResolveService;
import org.board.report.service.ReportService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;

/**
 * 신고 승인(docs/41)의 삭제·정지·작업 기록·처리 완료 알림(docs/45)은 한 트랜잭션이다: 마지막 기록이 실패하면 삭제와 정지,
 * 알림도 되돌려진다.
 */
@SpringBootTest
class ReportResolveTransactionIntegrationTest {

    @Autowired
    ReportResolveService reportResolveService;
    @Autowired
    ReportService reportService;
    @MockitoSpyBean
    AdminAuditLogRepository adminAuditLogRepository;
    @Autowired
    PostRepository postRepository;
    @Autowired
    PostReportRepository postReportRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    CommentRepository commentRepository;
    @Autowired
    CommentReportRepository commentReportRepository;
    @Autowired
    NotificationRepository notificationRepository;

    @Test
    void 승인_기록이_실패하면_정지와_삭제도_되돌려진다() {
        Member admin = new Member("admin@resolve-tx.com", "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        Member writer = memberRepository.save(new Member("writer@resolve-tx.com", "encoded", "작성자"));
        Member reporter = memberRepository.save(new Member("reporter@resolve-tx.com", "encoded", "신고자"));
        Post post = postRepository.save(new Post("제목", "본문", writer, boardRepository.findByCode("FREE").orElseThrow()));
        postReportRepository.save(new PostReport(post, reporter, ReportReason.SPAM, null));
        // 정지 기록(MEMBER_SUSPENDED)은 남고, 마지막의 승인 기록에서 실패한다
        doThrow(new IllegalStateException("기록 실패")).when(adminAuditLogRepository)
                .save(argThat((AdminAuditLog log) -> log != null
                        && log.getAction() == AdminAuditAction.POST_REPORTS_RESOLVED));

        assertThatThrownBy(() -> reportResolveService.resolve("admin@resolve-tx.com", post.getId(),
                new ReportResolveRequest(7, "사유"))).isInstanceOf(IllegalStateException.class);

        assertThat(postRepository.existsById(post.getId())).isTrue();
        assertThat(postReportRepository.countByPostIdAndDismissedAtIsNull(post.getId())).isOne();
        assertThat(memberRepository.findById(writer.getId()).orElseThrow().isSuspended()).isFalse();
        assertThat(notificationRepository.countByRecipientIdAndReadAtIsNull(reporter.getId()))
                .as("처리 완료 알림(docs/45)도 남지 않는다").isZero();
    }

    @Test
    void 댓글_승인_기록이_실패하면_정지와_삭제_표시와_신고_처리도_되돌려진다() {
        Member admin = new Member("admin@resolve-ctx.com", "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        Member writer = memberRepository.save(new Member("writer@resolve-ctx.com", "encoded", "작성자"));
        Member reporter = memberRepository.save(new Member("reporter@resolve-ctx.com", "encoded", "신고자"));
        Post post = postRepository.save(new Post("제목", "본문", writer, boardRepository.findByCode("FREE").orElseThrow()));
        Comment parent = commentRepository.save(new Comment(post, "댓글", writer));
        commentRepository.save(new Comment(post, "답글", reporter, parent)); // 답글이 있어 삭제 표시 경로
        commentReportRepository.save(new CommentReport(parent, reporter, ReportReason.ABUSE, null));
        doThrow(new IllegalStateException("기록 실패")).when(adminAuditLogRepository)
                .save(argThat((AdminAuditLog log) -> log != null
                        && log.getAction() == AdminAuditAction.COMMENT_REPORTS_RESOLVED));

        assertThatThrownBy(() -> reportResolveService.resolveComment("admin@resolve-ctx.com", parent.getId(),
                new ReportResolveRequest(7, "사유"))).isInstanceOf(IllegalStateException.class);

        assertThat(commentRepository.findById(parent.getId()).orElseThrow().isDeleted()).isFalse();
        assertThat(commentReportRepository.countByCommentIdAndDismissedAtIsNull(parent.getId())).isOne();
        assertThat(memberRepository.findById(writer.getId()).orElseThrow().isSuspended()).isFalse();
        assertThat(notificationRepository.countByRecipientIdAndReadAtIsNull(reporter.getId()))
                .as("처리 완료 알림(docs/45)도 남지 않는다").isZero();
    }

    @Test
    void 기각_기록이_실패하면_신고_처리와_처리_완료_알림도_되돌려진다() {
        Member admin = new Member("admin@dismiss-tx.com", "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        Member writer = memberRepository.save(new Member("writer@dismiss-tx.com", "encoded", "작성자"));
        Member reporter = memberRepository.save(new Member("reporter@dismiss-tx.com", "encoded", "신고자"));
        Post post = postRepository.save(new Post("제목", "본문", writer, boardRepository.findByCode("FREE").orElseThrow()));
        postReportRepository.save(new PostReport(post, reporter, ReportReason.SPAM, null));
        doThrow(new IllegalStateException("기록 실패")).when(adminAuditLogRepository)
                .save(argThat((AdminAuditLog log) -> log != null
                        && log.getAction() == AdminAuditAction.POST_REPORTS_DISMISSED));

        assertThatThrownBy(() -> reportService.dismiss("admin@dismiss-tx.com", post.getId()))
                .isInstanceOf(IllegalStateException.class);

        assertThat(postReportRepository.countByPostIdAndDismissedAtIsNull(post.getId())).isOne();
        assertThat(notificationRepository.countByRecipientIdAndReadAtIsNull(reporter.getId())).isZero();
    }
}
