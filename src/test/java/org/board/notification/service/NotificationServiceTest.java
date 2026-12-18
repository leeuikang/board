package org.board.notification.service;

import org.board.audit.service.AdminAuditLogService;
import org.board.board.domain.Board;
import org.board.board.repository.BoardRepository;
import jakarta.persistence.EntityManager;
import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.service.CommentService;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.notification.domain.Notification;
import org.board.notification.domain.NotificationType;
import org.board.notification.dto.NotificationResponse;
import org.board.notification.repository.NotificationRepository;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.report.domain.ReportReason;
import org.board.report.domain.ReportTarget;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.board.member.MemberFixtures.verified;

/** 알림(docs/22). 알림은 댓글 작성에서 만들어지므로 CommentService로 만든다. */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, NotificationService.class, CommentService.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class,
        JpaAuditingConfig.class})
class NotificationServiceTest {

    @Autowired
    BoardRepository boardRepository;

    private Board free() {
        return boardRepository.findByCode("FREE").orElseThrow();
    }

    static final String WRITER = "writer@test.com";
    static final String OTHER = "other@test.com";
    static final String THIRD = "third@test.com";

    @Autowired
    NotificationService notificationService;
    @Autowired
    CommentService commentService;
    @Autowired
    NotificationRepository notificationRepository;
    @Autowired
    PostRepository postRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    EntityManager entityManager;

    Member writer;
    Long postId;

    @BeforeEach
    void setUp() {
        writer = memberRepository.save(verified(new Member(WRITER, "encoded", "작성자")));
        memberRepository.save(verified(new Member(OTHER, "encoded", "다른사람")));
        memberRepository.save(verified(new Member(THIRD, "encoded", "세번째")));
        postId = postRepository.save(new Post("제목", "본문", writer, free())).getId();
    }

    private CommentResponse comment(String email, Long parentId) {
        return commentService.create(email, postId, new CommentCreateRequest("댓글", parentId));
    }

    private PageResponse<NotificationResponse> list(String email) {
        entityManager.flush();
        entityManager.clear();
        return notificationService.findMine(email, 0, 10);
    }

    private long unread(String email) {
        return notificationService.countUnread(email).count();
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    @Test
    void 내_글에_댓글이_달리면_글_작성자에게_알림이_생긴다() {
        CommentResponse c = comment(OTHER, null);

        PageResponse<NotificationResponse> page = list(WRITER);

        assertThat(page.content()).singleElement().satisfies(n -> {
            assertThat(n.type()).isEqualTo(NotificationType.COMMENT);
            assertThat(n.postId()).isEqualTo(postId);
            assertThat(n.commentId()).isEqualTo(c.id());
            assertThat(n.actor()).isEqualTo("다른사람");
            assertThat(n.createdAt()).isNotNull();
            assertThat(n.read()).isFalse();
        });
        assertThat(unread(WRITER)).isEqualTo(1);
        assertThat(list(OTHER).content()).isEmpty();
    }

    @Test
    void 내_댓글에_답글이_달리면_부모_댓글_작성자만_받는다() {
        CommentResponse parent = comment(OTHER, null); // 작성자에게 COMMENT
        CommentResponse reply = comment(THIRD, parent.id()); // 다른사람에게 REPLY (글 작성자는 받지 않음)

        assertThat(list(OTHER).content()).extracting(NotificationResponse::type, NotificationResponse::actor,
                NotificationResponse::commentId).containsExactly(tuple(NotificationType.REPLY, "세번째", reply.id()));
        assertThat(list(WRITER).content()).extracting(NotificationResponse::type)
                .containsExactly(NotificationType.COMMENT);
        assertThat(list(THIRD).content()).isEmpty();
    }

    @Test
    void 답글에_단_답글은_최상위_댓글에_붙지만_알림은_답한_답글의_작성자가_받는다() {
        CommentResponse parent = comment(OTHER, null);
        CommentResponse reply = comment(THIRD, parent.id()); // 다른사람에게 하나
        CommentResponse replyToReply = comment(WRITER, reply.id()); // 세번째에게. 다른사람은 받지 않는다

        assertThat(replyToReply.parentId()).isEqualTo(parent.id());
        assertThat(list(THIRD).content()).extracting(NotificationResponse::type, NotificationResponse::actor,
                NotificationResponse::commentId).containsExactly(tuple(NotificationType.REPLY, "작성자", replyToReply.id()));
        assertThat(list(OTHER).content()).hasSize(1);
    }

    @Test
    void 내_답글에_내가_답하면_최상위_댓글_작성자가_남이어도_알림이_없다() {
        CommentResponse parent = comment(OTHER, null); // 작성자에게 하나
        CommentResponse ownReply = comment(WRITER, parent.id()); // 다른사람에게 하나

        comment(WRITER, ownReply.id()); // 내 답글에 내가 답함

        assertThat(notificationRepository.count()).isEqualTo(2);
    }

    @Test
    void 내가_한_행동으로는_알림이_생기지_않는다() {
        CommentResponse own = comment(WRITER, null); // 내 글에 내 댓글
        comment(WRITER, own.id()); // 내 댓글에 내 답글

        assertThat(notificationRepository.count()).isZero();
    }

    @Test
    void 받는_사람이_탈퇴했으면_알림이_생기지_않는다() {
        CommentResponse parent = comment(OTHER, null); // 작성자에게 하나
        memberRepository.findByEmail(OTHER).orElseThrow().withdraw("unusable");
        entityManager.flush();

        comment(THIRD, parent.id()); // 탈퇴한 다른사람의 댓글에 답글

        assertThat(notificationRepository.count()).isEqualTo(1);
    }

    @Test
    void 읽음_처리하면_안_읽은_수가_줄고_두_번_해도_오류가_없다() {
        comment(OTHER, null);
        comment(THIRD, null);
        Long id = list(WRITER).content().get(0).id();

        notificationService.read(WRITER, id);
        notificationService.read(WRITER, id);

        assertThat(unread(WRITER)).isEqualTo(1);
        assertThat(list(WRITER).content()).extracting(NotificationResponse::read).containsExactly(true, false);
    }

    @Test
    void 남의_알림과_없는_알림을_읽음_처리하면_404다() {
        comment(OTHER, null);
        Long writersNotification = list(WRITER).content().get(0).id();

        assertThat(errorOf(() -> notificationService.read(OTHER, writersNotification)))
                .isEqualTo(ErrorCode.NOTIFICATION_NOT_FOUND);
        assertThat(errorOf(() -> notificationService.read(WRITER, 999L))).isEqualTo(ErrorCode.NOTIFICATION_NOT_FOUND);
        assertThat(unread(WRITER)).isEqualTo(1);
    }

    @Test
    void 모두_읽음은_내_알림만_읽음으로_바꾼다() {
        CommentResponse parent = comment(OTHER, null);
        comment(THIRD, null);
        comment(WRITER, parent.id()); // 다른사람에게

        notificationService.readAll(WRITER);

        assertThat(unread(WRITER)).isZero();
        assertThat(list(WRITER).content()).allMatch(NotificationResponse::read);
        assertThat(unread(OTHER)).isEqualTo(1);
    }

    @Test
    void 목록은_최신순으로_페이지를_나눈다() {
        Long first = comment(OTHER, null).id();
        Long second = comment(THIRD, null).id();
        Long third = comment(OTHER, null).id();
        entityManager.flush();
        entityManager.clear();

        PageResponse<NotificationResponse> page0 = notificationService.findMine(WRITER, 0, 2);
        PageResponse<NotificationResponse> page1 = notificationService.findMine(WRITER, 1, 2);

        assertThat(page0.content()).extracting(NotificationResponse::commentId).containsExactly(third, second);
        assertThat(page1.content()).extracting(NotificationResponse::commentId).containsExactly(first);
        assertThat(page0.totalElements()).isEqualTo(3);
        assertThat(page0.totalPages()).isEqualTo(2);
    }

    @Test
    void 없는_회원은_401이다() {
        assertThat(errorOf(() -> notificationService.findMine("none@test.com", 0, 10))).isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(errorOf(() -> notificationService.countUnread("none@test.com"))).isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(errorOf(() -> notificationService.read("none@test.com", 1L))).isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(errorOf(() -> notificationService.readAll("none@test.com"))).isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 댓글을_지우면_그_댓글의_알림이_지워진다() {
        Long removed = comment(OTHER, null).id();
        comment(THIRD, null);

        commentService.delete(OTHER, removed);

        assertThat(list(WRITER).content()).extracting(NotificationResponse::actor).containsExactly("세번째");
    }

    @Test
    void 답글이_있어_삭제_표시만_된_댓글의_알림도_지워지고_답글의_알림은_남는다() {
        Long parent = comment(OTHER, null).id(); // 작성자에게
        Long reply = comment(WRITER, parent).id(); // 다른사람에게

        commentService.delete(OTHER, parent); // 답글이 있어 삭제 표시만

        assertThat(list(WRITER).content()).isEmpty();
        assertThat(list(OTHER).content()).extracting(NotificationResponse::commentId).containsExactly(reply);
    }

    @Test
    void 글을_지우면_알림도_DB의_CASCADE로_함께_지워진다() {
        Long parent = comment(OTHER, null).id();
        comment(WRITER, parent);
        entityManager.flush();
        entityManager.clear();

        postRepository.deleteById(postId);
        entityManager.flush();

        assertThat(notificationRepository.count()).isZero();
    }

    @Test
    void 알림_목록_조회의_쿼리_수는_알림_수와_상관없이_일정하다() {
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        comment(OTHER, null);
        long few = listQueryCount(statistics);

        for (int i = 0; i < 8; i++) {
            memberRepository.save(verified(new Member("actor" + i + "@test.com", "encoded", "행동" + i)));
            commentService.create("actor" + i + "@test.com", postId, new CommentCreateRequest("댓글", null));
        }
        long many = listQueryCount(statistics);

        assertThat(many).isEqualTo(few);
    }

    @Test
    void 정리는_읽은_지_보관_기간이_지난_알림만_지우고_기간_안과_안_읽은_알림은_남긴다() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 1, 4, 30);
        Long old = comment(OTHER, null).id();
        Long recent = comment(THIRD, null).id();
        Long unread = comment(OTHER, null).id();
        Long writerId = writer.getId();
        notificationRepository.markRead(notificationIdOf(old), writerId, now.minusDays(30).minusSeconds(1));
        notificationRepository.markRead(notificationIdOf(recent), writerId, now.minusDays(30));

        int deleted = notificationService.deleteOldRead(now);

        assertThat(deleted).isEqualTo(1);
        assertThat(list(WRITER).content()).extracting(NotificationResponse::commentId, NotificationResponse::read)
                .containsExactly(tuple(unread, false), tuple(recent, true));
    }

    /** 신고 처리 완료 알림(docs/45)도 글·댓글이 없을 뿐 같은 기준으로 정리된다. */
    @Test
    void 정리는_신고_처리_완료_알림도_같은_기준으로_지운다() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 1, 4, 30);
        Long old = notificationRepository.save(
                new Notification(writer, ReportTarget.POST, ReportReason.SPAM, now.minusDays(40))).getId();
        Long unread = notificationRepository.save(
                new Notification(writer, ReportTarget.COMMENT, ReportReason.ABUSE, now.minusDays(40))).getId();
        notificationRepository.markRead(old, writer.getId(), now.minusDays(30).minusSeconds(1));

        assertThat(notificationService.deleteOldRead(now)).isEqualTo(1);
        assertThat(list(WRITER).content()).extracting(NotificationResponse::id).containsExactly(unread);
    }

    @Test
    void 지울_알림이_없으면_0을_돌려준다() {
        comment(OTHER, null);

        assertThat(notificationService.deleteOldRead(LocalDateTime.now())).isZero();
        assertThat(notificationRepository.count()).isEqualTo(1);
    }

    private Long notificationIdOf(Long commentId) {
        return notificationRepository.findAll().stream().filter(n -> n.getComment().getId().equals(commentId))
                .findFirst().orElseThrow().getId();
    }

    private long listQueryCount(Statistics statistics) {
        entityManager.flush();
        entityManager.clear();
        statistics.clear();
        PageResponse<NotificationResponse> page = notificationService.findMine(WRITER, 0, 10);
        assertThat(page.content()).allMatch(n -> n.actor() != null && n.postId() != null && n.commentId() != null);
        return statistics.getPrepareStatementCount();
    }
}
