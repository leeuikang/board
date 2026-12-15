package org.board.audit.service;

import jakarta.persistence.EntityManager;
import org.board.audit.domain.AdminAuditAction;
import org.board.audit.domain.AdminAuditTargetType;
import org.board.audit.dto.AdminAuditLogResponse;
import org.board.board.dto.BoardCreateRequest;
import org.board.board.dto.BoardUpdateRequest;
import org.board.board.repository.BoardRepository;
import org.board.board.service.BoardService;
import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.comment.service.CommentService;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.Role;
import org.board.member.dto.MemberSuspendRequest;
import org.board.member.dto.RoleChangeRequest;
import org.board.member.repository.MemberRepository;
import org.board.member.service.MemberService;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.post.service.PostService;
import org.board.report.dto.ReportCreateRequest;
import org.board.report.domain.ReportReason;
import org.board.report.service.ReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.assertj.core.api.Assertions.tuple;
import static org.board.member.MemberFixtures.verified;

/**
 * 관리자 작업 기록(docs/40): 남기는 작업, 남기지 않는 요청, 조회 필터, 보관 기간 정리.
 * 테스트마다 되돌리고, 다른 통합 테스트가 남긴 기록과 섞이지 않게 이 테스트의 관리자 id로 거른다.
 */
@SpringBootTest
@Transactional
class AdminAuditLogServiceTest {

    static final String ADMIN = "admin@audit.com";
    static final String USER = "user@audit.com";
    static final String REPORTER = "reporter@audit.com";

    @Autowired
    AdminAuditLogService auditService;
    @Autowired
    MemberService memberService;
    @Autowired
    PostService postService;
    @Autowired
    CommentService commentService;
    @Autowired
    ReportService reportService;
    @Autowired
    BoardService boardService;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    PostRepository postRepository;
    @Autowired
    CommentRepository commentRepository;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    EntityManager entityManager;

    Member admin;
    Member user;

    @BeforeEach
    void setUp() {
        admin = new Member(ADMIN, "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        user = memberRepository.save(verified(new Member(USER, "encoded", "회원")));
        memberRepository.save(verified(new Member(REPORTER, "encoded", "신고자")));
    }

    private Long post(Member author) {
        return postRepository.save(new Post("제목", "본문", author, boardRepository.findByCode("FREE").orElseThrow()))
                .getId();
    }

    private List<AdminAuditLogResponse> logs() {
        return logs(null);
    }

    private List<AdminAuditLogResponse> logs(AdminAuditAction action) {
        entityManager.flush();
        entityManager.clear();
        return auditService.findAll(ADMIN, admin.getId(), action, 0, 100).content();
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    @Test
    void 회원_작업은_대상_회원과_detail을_남기고_바뀌지_않은_요청은_남기지_않는다() {
        memberService.changeRole(ADMIN, new RoleChangeRequest(USER, Role.USER)); // 이미 USER
        memberService.unsuspend(ADMIN, USER); // 정지 중이 아님
        assertThat(logs()).isEmpty();

        memberService.suspend(ADMIN, new MemberSuspendRequest(USER, 7, "사유"));
        memberService.suspend(ADMIN, new MemberSuspendRequest(USER, null, "사유"));
        memberService.unsuspend(ADMIN, USER);
        memberService.changeRole(ADMIN, new RoleChangeRequest(USER, Role.ADMIN));

        List<AdminAuditLogResponse> logs = logs();
        assertThat(logs).extracting(AdminAuditLogResponse::action, AdminAuditLogResponse::targetType,
                        AdminAuditLogResponse::targetId)
                .containsExactly( // 최신순
                        tuple(AdminAuditAction.ROLE_CHANGED, AdminAuditTargetType.MEMBER, user.getId().toString()),
                        tuple(AdminAuditAction.MEMBER_UNSUSPENDED, AdminAuditTargetType.MEMBER, user.getId().toString()),
                        tuple(AdminAuditAction.MEMBER_SUSPENDED, AdminAuditTargetType.MEMBER, user.getId().toString()),
                        tuple(AdminAuditAction.MEMBER_SUSPENDED, AdminAuditTargetType.MEMBER, user.getId().toString()));
        assertThat(logs.get(0).detail()).isEqualTo("ADMIN");
        assertThat(logs.get(1).detail()).isNull();
        assertThat(logs.get(2).detail()).isEqualTo("PERMANENT");
        assertThat(logs.get(3).detail()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z"); // 초 단위
        assertThat(Instant.parse(logs.get(3).detail())).isAfter(Instant.now().plusSeconds(6 * 24 * 3600));
        assertThat(logs).allSatisfy(l -> {
            assertThat(l.adminId()).isEqualTo(admin.getId());
            assertThat(l.adminNickname()).isEqualTo("관리자");
            assertThat(l.createdAt()).isNotNull();
            assertThat(String.valueOf(l.detail())).doesNotContain("사유", USER); // 정지 사유·이메일은 남기지 않는다
        });
    }

    @Test
    void 남의_글_댓글_삭제는_남고_지운_뒤에도_기록이_남으며_자기_글_댓글_삭제는_남기지_않는다() {
        Long othersPost = post(user);
        Long othersComment = commentRepository.save(new Comment(postRepository.getReferenceById(othersPost), "댓글", user))
                .getId();
        Long ownPost = post(admin);
        Long ownComment = commentRepository.save(new Comment(postRepository.getReferenceById(othersPost), "내 댓글", admin))
                .getId();

        commentService.delete(ADMIN, ownComment);
        postService.delete(ADMIN, ownPost);
        commentService.delete(ADMIN, othersComment);
        postService.delete(ADMIN, othersPost);

        assertThat(postRepository.existsById(othersPost)).isFalse();
        assertThat(logs()).extracting(AdminAuditLogResponse::action, AdminAuditLogResponse::targetId,
                        AdminAuditLogResponse::detail)
                .containsExactly(
                        tuple(AdminAuditAction.POST_DELETED, othersPost.toString(), null),
                        tuple(AdminAuditAction.COMMENT_DELETED, othersComment.toString(), null));
    }

    @Test
    void 고정_해제는_바뀐_경우만_남는다() {
        Long postId = post(user);

        postService.unpin(ADMIN, postId); // 고정되지 않음
        postService.pin(ADMIN, postId);
        postService.pin(ADMIN, postId); // 이미 고정
        postService.unpin(ADMIN, postId);

        assertThat(logs()).extracting(AdminAuditLogResponse::action)
                .containsExactly(AdminAuditAction.POST_UNPINNED, AdminAuditAction.POST_PINNED);
    }

    @Test
    void 신고_기각은_신고가_0개여도_남고_detail에_수와_숨김_해제를_담는다() {
        Long postId = post(user);
        Long commentId = commentRepository.save(new Comment(postRepository.getReferenceById(postId), "댓글", user))
                .getId();
        reportService.report(REPORTER, postId, new ReportCreateRequest(ReportReason.SPAM, null));
        postRepository.hide(postId, LocalDateTime.now());

        reportService.dismiss(ADMIN, postId);
        reportService.dismissComment(ADMIN, commentId);

        assertThat(logs()).extracting(AdminAuditLogResponse::action, AdminAuditLogResponse::targetType,
                        AdminAuditLogResponse::targetId, AdminAuditLogResponse::detail)
                .containsExactly(
                        tuple(AdminAuditAction.COMMENT_REPORTS_DISMISSED, AdminAuditTargetType.COMMENT,
                                commentId.toString(), "count=0"),
                        tuple(AdminAuditAction.POST_REPORTS_DISMISSED, AdminAuditTargetType.POST,
                                postId.toString(), "count=1, unhidden"));
    }

    @Test
    void 게시판_작업은_코드와_이름을_남기고_바뀌지_않은_수정은_남기지_않는다() {
        boardService.create(ADMIN, new BoardCreateRequest("AUDIT", "감사", false));
        boardService.update(ADMIN, "AUDIT", new BoardUpdateRequest("감사", false)); // 그대로
        boardService.update(ADMIN, "AUDIT", new BoardUpdateRequest("감사", true));
        boardService.update(ADMIN, "AUDIT", new BoardUpdateRequest("감사2", true));
        boardService.delete(ADMIN, "AUDIT");

        assertThat(boardRepository.findByCode("AUDIT")).isEmpty();
        assertThat(logs()).extracting(AdminAuditLogResponse::action, AdminAuditLogResponse::targetType,
                        AdminAuditLogResponse::targetId, AdminAuditLogResponse::detail)
                .containsExactly(
                        tuple(AdminAuditAction.BOARD_DELETED, AdminAuditTargetType.BOARD, "AUDIT", "감사2"), // 지운 게시판의 이름
                        tuple(AdminAuditAction.BOARD_UPDATED, AdminAuditTargetType.BOARD, "AUDIT", "감사2, adminOnly=true"),
                        tuple(AdminAuditAction.BOARD_UPDATED, AdminAuditTargetType.BOARD, "AUDIT", "감사, adminOnly=true"), // 관리자 전용만 바뀜
                        tuple(AdminAuditAction.BOARD_CREATED, AdminAuditTargetType.BOARD, "AUDIT", "감사"));
    }

    @Test
    void 실패한_작업은_남기지_않는다() {
        Member otherAdmin = new Member("admin2@audit.com", "encoded", "관리자2");
        otherAdmin.changeRole(Role.ADMIN);
        memberRepository.save(otherAdmin);
        Long postId = post(user);
        boardService.create(ADMIN, new BoardCreateRequest("AUDITX", "감사", false));
        postRepository.save(new Post("제목", "본문", user, boardRepository.findByCode("AUDITX").orElseThrow()));
        int before = logs().size();

        assertThat(errorOf(() -> memberService.suspend(ADMIN, new MemberSuspendRequest("admin2@audit.com", 1, "사유"))))
                .isEqualTo(ErrorCode.CANNOT_SUSPEND_ADMIN);
        assertThat(errorOf(() -> memberService.changeRole(ADMIN, new RoleChangeRequest("admin2@audit.com", Role.USER))))
                .isEqualTo(ErrorCode.CANNOT_DEMOTE_ADMIN);
        assertThat(errorOf(() -> boardService.delete(ADMIN, "AUDITX"))).isEqualTo(ErrorCode.BOARD_NOT_EMPTY);
        assertThat(errorOf(() -> boardService.create(ADMIN, new BoardCreateRequest("AUDITX", "감사", false))))
                .isEqualTo(ErrorCode.DUPLICATE_BOARD);
        assertThat(errorOf(() -> postService.delete(USER, post(otherAdmin)))).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(errorOf(() -> reportService.dismiss(ADMIN, 999_999L))).isEqualTo(ErrorCode.POST_NOT_FOUND);
        assertThat(errorOf(() -> postService.pin(USER, postId))).isEqualTo(ErrorCode.FORBIDDEN);

        assertThat(logs()).hasSize(before);
    }

    @Test
    void 관리자와_작업으로_거르고_관리자가_아니면_FORBIDDEN이다() {
        Member otherAdmin = new Member("admin2@audit.com", "encoded", "관리자2");
        otherAdmin.changeRole(Role.ADMIN);
        memberRepository.save(otherAdmin);
        Long postId = post(user);
        postService.pin(ADMIN, postId);
        postService.unpin("admin2@audit.com", postId);
        postService.pin("admin2@audit.com", postId);
        entityManager.flush();
        entityManager.clear();

        assertThat(auditService.findAll(ADMIN, otherAdmin.getId(), null, 0, 10).content())
                .extracting(AdminAuditLogResponse::action, AdminAuditLogResponse::adminNickname)
                .containsExactly(tuple(AdminAuditAction.POST_PINNED, "관리자2"),
                        tuple(AdminAuditAction.POST_UNPINNED, "관리자2"));
        assertThat(auditService.findAll(ADMIN, otherAdmin.getId(), AdminAuditAction.POST_UNPINNED, 0, 10).content())
                .hasSize(1);
        assertThat(logs(AdminAuditAction.POST_PINNED)).hasSize(1);
        assertThat(logs(AdminAuditAction.POST_UNPINNED)).isEmpty();
        assertThat(auditService.findAll(ADMIN, null, AdminAuditAction.POST_PINNED, 0, 100).content())
                .extracting(AdminAuditLogResponse::adminId).contains(admin.getId(), otherAdmin.getId());

        assertThat(errorOf(() -> auditService.findAll(USER, null, null, 0, 10))).isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void 관리자가_그_뒤_탈퇴했으면_닉네임은_탈퇴한_회원이고_id는_그대로다() {
        Member otherAdmin = new Member("admin2@audit.com", "encoded", "관리자2");
        otherAdmin.changeRole(Role.ADMIN);
        memberRepository.save(otherAdmin);
        postService.pin(ADMIN, post(user));
        // 관리자는 API로 탈퇴할 수 없다(13). DB에서 역할을 내린 뒤 탈퇴한 경우를 엔티티로 만든다
        Member leaving = memberRepository.findById(admin.getId()).orElseThrow(); // 고정의 일괄 갱신으로 분리되었으므로 다시 읽는다
        leaving.changeRole(Role.USER);
        leaving.withdraw("encoded");
        entityManager.flush();
        entityManager.clear();

        assertThat(auditService.findAll("admin2@audit.com", null, null, 0, 100).content())
                .filteredOn(l -> l.adminId().equals(admin.getId()))
                .extracting(AdminAuditLogResponse::action, AdminAuditLogResponse::adminNickname)
                .containsExactly(tuple(AdminAuditAction.POST_PINNED, "탈퇴한 회원"));
    }

    @Test
    void 보관_기간이_지난_기록만_지운다() {
        postService.pin(ADMIN, post(user));
        entityManager.flush();

        auditService.deleteOld(LocalDateTime.now().plusDays(364));
        assertThat(logs()).hasSize(1);
        auditService.deleteOld(LocalDateTime.now().plusDays(366));
        assertThat(logs()).isEmpty();
    }
}
