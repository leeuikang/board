package org.board.report.service;

import org.board.audit.service.AdminAuditLogService;
import org.board.notification.service.MentionNotifier;
import org.board.notification.service.ReportProcessedNotifier;
import org.board.board.domain.Board;
import org.board.board.repository.BoardRepository;
import jakarta.persistence.EntityManager;
import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.comment.service.CommentService;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.Role;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.report.domain.ReportReason;
import org.board.report.dto.ReportCreateRequest;
import org.board.report.dto.ReportedCommentResponse;
import org.board.report.repository.CommentReportRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.board.member.MemberFixtures.verified;

/** 댓글 신고(docs/17). */
@DataJpaTest
@Import({AdminAuditLogService.class, ReportService.class, CommentService.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, ReportProcessedNotifier.class, JpaAuditingConfig.class})
class CommentReportServiceTest {

    @Autowired
    BoardRepository boardRepository;

    private Board free() {
        return boardRepository.findByCode("FREE").orElseThrow();
    }

    static final String WRITER = "writer@test.com";
    static final String REPORTER = "reporter@test.com";
    static final String REPORTER2 = "reporter2@test.com";
    static final String ADMIN = "admin@test.com";

    @Autowired
    ReportService reportService;
    @Autowired
    CommentService commentService;
    @Autowired
    CommentReportRepository reportRepository;
    @Autowired
    CommentRepository commentRepository;
    @Autowired
    PostRepository postRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    EntityManager entityManager;

    Member writer;
    Post post;

    @BeforeEach
    void setUp() {
        writer = memberRepository.save(verified(new Member(WRITER, "encoded", "작성자")));
        memberRepository.save(verified(new Member(REPORTER, "encoded", "신고자")));
        memberRepository.save(verified(new Member(REPORTER2, "encoded", "신고자2")));
        Member admin = verified(new Member(ADMIN, "encoded", "관리자"));
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        post = postRepository.save(new Post("제목", "본문", writer, free()));
    }

    private Long comment(String content) {
        return commentRepository.save(new Comment(post, content, writer)).getId();
    }

    private static ReportCreateRequest spam() {
        return new ReportCreateRequest(ReportReason.SPAM, null);
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    @Test
    void 신고하면_저장되고_설명은_공백을_지운다() {
        Long commentId = comment("스팸");

        reportService.reportComment(REPORTER, commentId, new ReportCreateRequest(ReportReason.ABUSE, "  욕설  "));
        reportService.reportComment(REPORTER2, commentId, new ReportCreateRequest(ReportReason.SPAM, "   "));

        assertThat(reportRepository.findAll()).extracting(r -> r.getReason(), r -> r.getDetail())
                .containsExactlyInAnyOrder(
                        org.assertj.core.api.Assertions.tuple(ReportReason.ABUSE, "욕설"),
                        org.assertj.core.api.Assertions.tuple(ReportReason.SPAM, null));
    }

    @Test
    void 같은_댓글을_두_번_신고하면_409고_자기_댓글은_400이고_없는_댓글은_404다() {
        Long commentId = comment("스팸");
        reportService.reportComment(REPORTER, commentId, spam());

        assertThat(errorOf(() -> reportService.reportComment(REPORTER, commentId, spam())))
                .isEqualTo(ErrorCode.ALREADY_REPORTED_COMMENT);
        assertThat(errorOf(() -> reportService.reportComment(WRITER, commentId, spam())))
                .isEqualTo(ErrorCode.CANNOT_REPORT_OWN_COMMENT);
        assertThat(errorOf(() -> reportService.reportComment(REPORTER, 999L, spam())))
                .isEqualTo(ErrorCode.COMMENT_NOT_FOUND);
        assertThat(reportRepository.count()).isEqualTo(1);
    }

    @Test
    void 기타_사유는_설명이_필수고_없는_회원은_401이다() {
        Long commentId = comment("스팸");

        assertThat(errorOf(() -> reportService.reportComment(REPORTER, commentId,
                new ReportCreateRequest(ReportReason.ETC, " "))))
                .isEqualTo(ErrorCode.REPORT_DETAIL_REQUIRED);
        assertThat(errorOf(() -> reportService.reportComment("none@test.com", commentId, spam())))
                .isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(reportRepository.count()).isZero();
    }

    @Test
    void 관리자_목록은_댓글_단위로_묶어_최근_신고_순이고_글_신고와_섞이지_않는다() {
        Long first = comment("첫째");
        Long second = comment("둘째");
        reportService.reportComment(REPORTER, first, spam());
        reportService.reportComment(REPORTER2, first, new ReportCreateRequest(ReportReason.ABUSE, null));
        reportService.reportComment(REPORTER, second, spam());

        PageResponse<ReportedCommentResponse> list = reportService.findPendingComments(ADMIN, 0, 10);

        assertThat(list.totalElements()).isEqualTo(2);
        assertThat(list.content()).extracting(ReportedCommentResponse::commentId).containsExactly(second, first);
        ReportedCommentResponse top = list.content().get(1);
        assertThat(top.postId()).isEqualTo(post.getId());
        assertThat(top.content()).isEqualTo("첫째");
        assertThat(top.author()).isEqualTo("작성자");
        assertThat(top.reportCount()).isEqualTo(2);
        assertThat(top.reasonCounts()).containsEntry(ReportReason.SPAM, 1L).containsEntry(ReportReason.ABUSE, 1L)
                .containsEntry(ReportReason.ILLEGAL, 0L).containsEntry(ReportReason.ETC, 0L);
    }

    @Test
    void 관리자가_아니면_목록과_기각이_403이고_없는_회원은_401이다() {
        Long commentId = comment("스팸");

        assertThat(errorOf(() -> reportService.findPendingComments(REPORTER, 0, 10))).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(errorOf(() -> reportService.dismissComment(REPORTER, commentId))).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(errorOf(() -> reportService.findPendingComments("none@test.com", 0, 10)))
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 기각하면_목록에서_사라지고_없는_댓글은_404며_기각한_회원은_다시_신고할_수_없다() {
        Long commentId = comment("스팸");
        reportService.reportComment(REPORTER, commentId, spam());

        reportService.dismissComment(ADMIN, commentId);
        entityManager.flush();
        entityManager.clear();

        assertThat(reportService.findPendingComments(ADMIN, 0, 10).content()).isEmpty();
        assertThat(errorOf(() -> reportService.dismissComment(ADMIN, 999L))).isEqualTo(ErrorCode.COMMENT_NOT_FOUND);
        assertThat(errorOf(() -> reportService.reportComment(REPORTER, commentId, spam())))
                .isEqualTo(ErrorCode.ALREADY_REPORTED_COMMENT);
        reportService.reportComment(REPORTER2, commentId, spam()); // 다른 회원의 새 신고는 다시 올라온다
        assertThat(reportService.findPendingComments(ADMIN, 0, 10).content()).hasSize(1);
    }

    @Test
    void 댓글을_지우면_신고도_함께_지워진다() {
        Long commentId = comment("스팸");
        reportService.reportComment(REPORTER, commentId, spam());
        entityManager.flush();
        entityManager.clear();

        commentService.delete(ADMIN, commentId); // 신고된 댓글은 관리자가 지운다(docs/42)
        entityManager.flush();
        entityManager.clear();

        assertThat(reportRepository.count()).isZero();
    }

    @Test
    void 글을_지우면_댓글의_신고도_함께_지워진다() {
        Long commentId = comment("스팸");
        reportService.reportComment(REPORTER, commentId, spam());
        entityManager.flush();
        entityManager.clear();

        postRepository.deleteById(post.getId());
        entityManager.flush();
        entityManager.clear();

        assertThat(reportRepository.count()).isZero();
    }

    @Test
    void 삭제_표시된_댓글은_신고할_수_없고_삭제_표시될_때_기존_신고가_처리된다() {
        Long parentId = comment("부모");
        commentRepository.save(new Comment(post, "답글", writer, commentRepository.findById(parentId).orElseThrow()));
        reportService.reportComment(REPORTER, parentId, spam());

        commentService.delete(ADMIN, parentId); // 신고된 댓글은 관리자가 지운다(docs/42). 답글이 있어 삭제 표시만 된다
        entityManager.flush();
        entityManager.clear();

        assertThat(reportService.findPendingComments(ADMIN, 0, 10).content()).isEmpty();
        assertThat(reportRepository.count()).isEqualTo(1); // 행은 남고 처리됨이다
        assertThat(reportRepository.findAll().get(0).getDismissedAt()).isNotNull();
        assertThat(errorOf(() -> reportService.reportComment(REPORTER2, parentId, spam())))
                .isEqualTo(ErrorCode.COMMENT_NOT_FOUND);
    }
}
