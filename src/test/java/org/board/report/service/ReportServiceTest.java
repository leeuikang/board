package org.board.report.service;

import org.board.audit.service.AdminAuditLogService;
import org.board.board.domain.Board;
import org.board.board.repository.BoardRepository;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.Role;
import org.board.member.repository.MemberRepository;
import org.board.notification.service.ReportProcessedNotifier;
import org.board.member.service.SecurityEventLogger;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.report.domain.ReportReason;
import org.board.report.dto.ReportCreateRequest;
import org.board.report.dto.ReportedPostResponse;
import org.board.report.repository.PostReportRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.board.member.MemberFixtures.verified;

@DataJpaTest
@Import({AdminAuditLogService.class, ReportService.class, SecurityEventLogger.class, ReportProcessedNotifier.class,
        JpaAuditingConfig.class})
class ReportServiceTest {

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
    PostReportRepository reportRepository;

    @Autowired
    PostRepository postRepository;

    @Autowired
    MemberRepository memberRepository;

    Member writer;

    @BeforeEach
    void setUp() {
        writer = memberRepository.save(verified(new Member(WRITER, "encoded", "작성자")));
        memberRepository.save(verified(new Member(REPORTER, "encoded", "신고자")));
        memberRepository.save(verified(new Member(REPORTER2, "encoded", "신고자2")));
        Member admin = verified(new Member(ADMIN, "encoded", "관리자"));
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
    }

    private Long createPost(String title) {
        return postRepository.save(new Post(title, "본문", writer, free())).getId();
    }

    private static ReportCreateRequest spam() {
        return new ReportCreateRequest(ReportReason.SPAM, null);
    }

    private static ErrorCode errorCodeOf(Throwable e) {
        return ((BusinessException) e).getErrorCode();
    }

    @Test
    void 신고하면_저장된다() {
        Long postId = createPost("스팸");

        reportService.report(REPORTER, postId, new ReportCreateRequest(ReportReason.ABUSE, "욕설이 있습니다"));

        assertThat(reportRepository.findAll()).singleElement().satisfies(r -> {
            assertThat(r.getReason()).isEqualTo(ReportReason.ABUSE);
            assertThat(r.getDetail()).isEqualTo("욕설이 있습니다");
            assertThat(r.getDismissedAt()).isNull();
        });
    }

    @Test
    void 빈_설명은_null로_저장하고_설명의_앞뒤_공백은_지운다() {
        Long blank = createPost("빈 설명");
        Long padded = createPost("공백 설명");

        reportService.report(REPORTER, blank, new ReportCreateRequest(ReportReason.SPAM, "   "));
        reportService.report(REPORTER, padded, new ReportCreateRequest(ReportReason.ETC, "  저작권 침해 "));

        assertThat(reportRepository.findAll())
                .extracting(r -> r.getPost().getId(), r -> r.getDetail())
                .containsExactlyInAnyOrder(tuple(blank, null), tuple(padded, "저작권 침해"));
    }

    @Test
    void 기타_사유는_설명이_없으면_REPORT_DETAIL_REQUIRED다() {
        Long postId = createPost("글");

        assertThatThrownBy(() -> reportService.report(REPORTER, postId, new ReportCreateRequest(ReportReason.ETC, null)))
                .extracting(ReportServiceTest::errorCodeOf).isEqualTo(ErrorCode.REPORT_DETAIL_REQUIRED);
        assertThatThrownBy(() -> reportService.report(REPORTER, postId, new ReportCreateRequest(ReportReason.ETC, "  ")))
                .extracting(ReportServiceTest::errorCodeOf).isEqualTo(ErrorCode.REPORT_DETAIL_REQUIRED);

        reportService.report(REPORTER, postId, new ReportCreateRequest(ReportReason.ETC, "저작권 침해"));
        assertThat(reportRepository.count()).isEqualTo(1);
    }

    @Test
    void 자기_글은_신고할_수_없다() {
        Long postId = createPost("내 글");

        assertThatThrownBy(() -> reportService.report(WRITER, postId, spam()))
                .extracting(ReportServiceTest::errorCodeOf).isEqualTo(ErrorCode.CANNOT_REPORT_OWN_POST);
        assertThat(reportRepository.count()).isZero();
    }

    @Test
    void 같은_글을_두_번_신고하면_ALREADY_REPORTED다() {
        Long postId = createPost("글");
        reportService.report(REPORTER, postId, spam());

        assertThatThrownBy(() -> reportService.report(REPORTER, postId, new ReportCreateRequest(ReportReason.ABUSE, null)))
                .extracting(ReportServiceTest::errorCodeOf).isEqualTo(ErrorCode.ALREADY_REPORTED);
        assertThat(reportRepository.count()).isEqualTo(1);
    }

    @Test
    void 없는_글은_POST_NOT_FOUND_없는_회원은_UNAUTHORIZED다() {
        assertThatThrownBy(() -> reportService.report(REPORTER, 999L, spam()))
                .extracting(ReportServiceTest::errorCodeOf).isEqualTo(ErrorCode.POST_NOT_FOUND);
        Long postId = createPost("글");
        assertThatThrownBy(() -> reportService.report("none@test.com", postId, spam()))
                .extracting(ReportServiceTest::errorCodeOf).isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 신고_목록은_글_단위로_묶어_최근_신고_순으로_보여준다() throws InterruptedException {
        Long older = createPost("먼저 신고된 글");
        Long newer = createPost("나중에 신고된 글");
        createPost("신고 없는 글");
        reportService.report(REPORTER, older, spam());
        Thread.sleep(5);
        reportService.report(REPORTER2, older, new ReportCreateRequest(ReportReason.ABUSE, null));
        Thread.sleep(5);
        reportService.report(REPORTER, newer, spam());

        PageResponse<ReportedPostResponse> page = reportService.findPending(ADMIN, 0, 10);

        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.content()).extracting(ReportedPostResponse::postId).containsExactly(newer, older);
        ReportedPostResponse first = page.content().get(1);
        assertThat(first.title()).isEqualTo("먼저 신고된 글");
        assertThat(first.author()).isEqualTo("작성자");
        assertThat(first.reportCount()).isEqualTo(2);
        assertThat(first.reasonCounts()).isEqualTo(Map.of(
                ReportReason.SPAM, 1L, ReportReason.ABUSE, 1L, ReportReason.ILLEGAL, 0L, ReportReason.ETC, 0L));
        assertThat(first.lastReportedAt()).isBefore(page.content().get(0).lastReportedAt());
    }

    @Test
    void 신고_목록은_페이지를_나눈다() {
        for (int i = 0; i < 3; i++) {
            reportService.report(REPORTER, createPost("글" + i), spam());
        }

        PageResponse<ReportedPostResponse> second = reportService.findPending(ADMIN, 1, 2);

        assertThat(second.content()).hasSize(1);
        assertThat(second.totalElements()).isEqualTo(3);
        assertThat(second.totalPages()).isEqualTo(2);
    }

    @Test
    void 기각하면_목록에서_사라지고_같은_회원은_다시_신고할_수_없지만_다른_회원의_신고는_다시_올라온다() {
        Long postId = createPost("멀쩡한 글");
        reportService.report(REPORTER, postId, spam());

        reportService.dismiss(ADMIN, postId);

        assertThat(reportService.findPending(ADMIN, 0, 10).content()).isEmpty();
        assertThat(reportRepository.findAll()).singleElement()
                .satisfies(r -> assertThat(r.getDismissedAt()).isNotNull());
        assertThatThrownBy(() -> reportService.report(REPORTER, postId, spam()))
                .extracting(ReportServiceTest::errorCodeOf).isEqualTo(ErrorCode.ALREADY_REPORTED);

        reportService.report(REPORTER2, postId, new ReportCreateRequest(ReportReason.ABUSE, null));
        assertThat(reportService.findPending(ADMIN, 0, 10).content()).singleElement().satisfies(r -> {
            assertThat(r.postId()).isEqualTo(postId);
            assertThat(r.reportCount()).isEqualTo(1); // 기각된 신고는 세지 않는다
            assertThat(r.reasonCounts()).containsEntry(ReportReason.SPAM, 0L).containsEntry(ReportReason.ABUSE, 1L);
        });
    }

    @Test
    void 없는_글을_기각하면_POST_NOT_FOUND다() {
        assertThatThrownBy(() -> reportService.dismiss(ADMIN, 999L))
                .extracting(ReportServiceTest::errorCodeOf).isEqualTo(ErrorCode.POST_NOT_FOUND);
    }

    @Test
    void 관리자가_아니면_목록과_기각이_FORBIDDEN이다() {
        Long postId = createPost("글");
        reportService.report(REPORTER, postId, spam());

        assertThatThrownBy(() -> reportService.findPending(REPORTER, 0, 10))
                .extracting(ReportServiceTest::errorCodeOf).isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> reportService.dismiss(REPORTER, postId))
                .extracting(ReportServiceTest::errorCodeOf).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(reportRepository.findAll()).singleElement()
                .satisfies(r -> assertThat(r.getDismissedAt()).isNull());
    }

    @Test
    void 글을_지우면_신고도_DB가_함께_지운다() {
        Long reported = createPost("지울 글");
        Long kept = createPost("남는 글");
        reportService.report(REPORTER, reported, spam());
        reportService.report(REPORTER, kept, spam());

        postRepository.deleteById(reported);
        postRepository.flush();

        assertThat(reportRepository.findAll()).singleElement()
                .satisfies(r -> assertThat(r.getPost().getId()).isEqualTo(kept));
    }
}
