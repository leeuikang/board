package org.board.post.service;

import jakarta.persistence.EntityManager;
import org.board.attachment.service.AttachmentService;
import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.notification.service.MentionNotifier;
import org.board.board.repository.BoardRepository;
import org.board.comment.domain.Comment;
import org.board.comment.dto.CommentResponse;
import org.board.comment.repository.CommentRepository;
import org.board.global.config.JpaAuditingConfig;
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
import org.board.poll.service.PollService;
import org.board.post.domain.Post;
import org.board.post.dto.MemberPostsResponse;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.repository.PostRepository;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 회원 글 목록과 응답의 작성자 id(docs/27). */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, PostService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class MemberPostServiceTest {

    @Autowired
    PostService postService;
    @Autowired
    PostRepository postRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    CommentRepository commentRepository;
    @Autowired
    NotificationRepository notificationRepository;
    @Autowired
    EntityManager entityManager;

    Member writer;
    Member other;

    @BeforeEach
    void setUp() {
        writer = memberRepository.save(new Member("writer@test.com", "encoded", "작성자"));
        other = memberRepository.save(new Member("other@test.com", "encoded", "다른사람"));
    }

    private Post post(Member member, String boardCode, String title) {
        return postRepository.save(new Post(title, "본문", member, boardRepository.findByCode(boardCode).orElseThrow()));
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    @Test
    void 그_회원의_글만_게시판과_무관하게_공지까지_최신순으로_닉네임과_함께_돌려준다() {
        Long first = post(writer, "FREE", "첫 글").getId();
        post(other, "FREE", "남의 글");
        Long notice = post(writer, "NOTICE", "공지").getId();
        Long qna = post(writer, "QNA", "질문").getId();
        flushAndClear();

        MemberPostsResponse response = postService.findByMember(null, writer.getId(), 0, 10);

        assertThat(response.nickname()).isEqualTo("작성자");
        assertThat(response.posts().content()).extracting(PostSummaryResponse::id).containsExactly(qna, notice, first);
        assertThat(response.posts().content()).allSatisfy(p -> {
            assertThat(p.author()).isEqualTo("작성자");
            assertThat(p.authorId()).isEqualTo(writer.getId());
        });
        assertThat(response.posts().totalElements()).isEqualTo(3);
    }

    @Test
    void 글이_없어도_닉네임과_빈_페이지를_돌려주고_페이지를_나눈다() {
        assertThat(postService.findByMember(null, other.getId(), 0, 10).posts().content()).isEmpty();
        assertThat(postService.findByMember(null, other.getId(), 0, 10).nickname()).isEqualTo("다른사람");

        for (int i = 0; i < 3; i++) {
            post(writer, "FREE", "글" + i);
        }
        flushAndClear();
        MemberPostsResponse page1 = postService.findByMember(null, writer.getId(), 1, 2);
        assertThat(page1.posts().content()).extracting(PostSummaryResponse::title).containsExactly("글0");
        assertThat(page1.posts().totalPages()).isEqualTo(2);
    }

    @Test
    void 없는_회원은_404이고_탈퇴한_회원은_탈퇴한_회원입니다_404다() {
        post(writer, "FREE", "남는 글");
        writer.withdraw("unusable");
        flushAndClear();

        assertThat(errorOf(() -> postService.findByMember(null, 999_999L, 0, 10))).isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
        assertThat(errorOf(() -> postService.findByMember(null, writer.getId(), 0, 10))).isEqualTo(ErrorCode.MEMBER_WITHDRAWN);
    }

    @Test
    void 탈퇴한_작성자의_글은_authorId가_null이다() {
        Long postId = post(writer, "FREE", "글").getId();
        writer.withdraw("unusable");
        flushAndClear();

        assertThat(postService.findById(postId, null, "127.0.0.1").authorId()).isNull();
        assertThat(postService.findById(postId, null, "127.0.0.1").author()).isEqualTo("탈퇴한 회원");
    }

    @Test
    void 댓글의_authorId는_삭제_표시되거나_작성자가_탈퇴하면_null이다() {
        Post post = post(writer, "FREE", "글");
        Comment live = commentRepository.save(new Comment(post, "댓글", other));
        Comment deleted = commentRepository.save(new Comment(post, "지운 댓글", other));
        deleted.markDeleted();
        Comment byWithdrawn = commentRepository.save(new Comment(post, "탈퇴 전 댓글", writer));
        writer.withdraw("unusable");
        flushAndClear();

        assertThat(CommentResponse.from(commentRepository.findById(live.getId()).orElseThrow(), false).authorId())
                .isEqualTo(other.getId());
        assertThat(CommentResponse.from(commentRepository.findById(deleted.getId()).orElseThrow(), false).authorId())
                .isNull();
        assertThat(CommentResponse.from(commentRepository.findById(byWithdrawn.getId()).orElseThrow(), false).authorId())
                .isNull();
    }

    @Test
    void 알림의_actorId는_행동한_회원이고_탈퇴했으면_null이다() {
        Post post = post(writer, "FREE", "글");
        Comment comment = commentRepository.save(new Comment(post, "댓글", other));
        Long id = notificationRepository.save(new Notification(writer, NotificationType.COMMENT, comment)).getId();
        flushAndClear();
        assertThat(NotificationResponse.from(notificationRepository.findById(id).orElseThrow()).actorId())
                .isEqualTo(other.getId());

        memberRepository.findById(other.getId()).orElseThrow().withdraw("unusable");
        flushAndClear();
        assertThat(NotificationResponse.from(notificationRepository.findById(id).orElseThrow()).actorId()).isNull();
    }

    @Test
    void 회원_글_목록의_쿼리_수는_글_수와_상관없이_일정하다() {
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        post(writer, "FREE", "글");
        long few = queryCount(statistics);

        for (int i = 0; i < 8; i++) {
            post(writer, i % 2 == 0 ? "QNA" : "NOTICE", "글" + i);
        }
        long many = queryCount(statistics);

        assertThat(many).isEqualTo(few);
    }

    private long queryCount(Statistics statistics) {
        flushAndClear();
        statistics.clear();
        MemberPostsResponse response = postService.findByMember(null, writer.getId(), 0, 10);
        assertThat(response.posts().content()).allMatch(p -> p.board() != null && p.authorId() != null);
        return statistics.getPrepareStatementCount();
    }
}
