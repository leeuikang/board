package org.board.post.service;

import jakarta.persistence.EntityManager;
import org.board.comment.domain.CommentSort;
import org.board.attachment.service.AttachmentService;
import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.notification.service.MentionNotifier;
import org.board.board.repository.BoardRepository;
import org.board.comment.domain.Comment;
import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.dto.CommentThreadResponse;
import org.board.comment.repository.CommentRepository;
import org.board.comment.service.CommentService;
import org.board.global.config.JpaAuditingConfig;
import org.board.member.domain.Member;
import org.board.member.domain.MemberBlock;
import org.board.member.domain.Role;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.notification.repository.NotificationRepository;
import org.board.poll.service.PollService;
import org.board.post.domain.Post;
import org.board.post.domain.PostSort;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.repository.PostRepository;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.board.member.MemberFixtures.verified;

/** 차단한 회원의 글·댓글·알림(docs/30). 로그인한 내 요청에만 적용되고, 로그인하지 않으면 지금과 같다. */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, PostService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, CommentService.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class,
        JpaAuditingConfig.class})
class BlockedContentServiceTest {

    static final String VIEWER = "viewer@test.com";
    static final String BLOCKED = "blocked@test.com";
    static final String OTHER = "other@test.com";

    @Autowired
    PostService postService;
    @Autowired
    CommentService commentService;
    @Autowired
    PostRepository postRepository;
    @Autowired
    CommentRepository commentRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    MemberBlockRepository memberBlockRepository;
    @Autowired
    NotificationRepository notificationRepository;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    EntityManager entityManager;

    Member viewer;
    Member blocked;
    Member other;

    @BeforeEach
    void setUp() {
        viewer = memberRepository.save(verified(new Member(VIEWER, "encoded", "나")));
        blocked = verified(new Member(BLOCKED, "encoded", "차단된"));
        blocked.changeRole(Role.ADMIN); // 관리자도 차단할 수 있다. 공지 게시판에 글을 쓰려고 관리자로 둔다
        memberRepository.save(blocked);
        other = memberRepository.save(verified(new Member(OTHER, "encoded", "남")));
        memberBlockRepository.save(new MemberBlock(viewer, blocked));
    }

    private Post post(Member member, String boardCode, String title) {
        return postRepository.save(new Post(title, "본문", member, boardRepository.findByCode(boardCode).orElseThrow()));
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private List<String> titles(String viewerEmail, String board, String keyword) {
        return postService.findAll(viewerEmail, board, keyword, null, PostSort.LATEST, 0, 10).content().stream()
                .map(PostSummaryResponse::title).toList();
    }

    @Test
    void 로그인한_내_글_목록과_검색에서_차단한_회원의_글이_빠지고_로그인하지_않으면_그대로다() {
        post(blocked, "FREE", "차단 글");
        post(other, "FREE", "남 글");
        post(blocked, "QNA", "차단 질문");
        flushAndClear();

        assertThat(titles(VIEWER, null, null)).containsExactly("남 글");
        assertThat(titles(VIEWER, "FREE", null)).containsExactly("남 글");
        assertThat(titles(VIEWER, "QNA", null)).isEmpty();
        assertThat(titles(VIEWER, null, "글")).containsExactly("남 글");
        assertThat(titles(VIEWER, "FREE", "글")).containsExactly("남 글");
        assertThat(postService.findAll(VIEWER, null, null, null, PostSort.LATEST, 0, 10).totalElements()).isEqualTo(1);

        assertThat(titles(null, null, null)).containsExactly("차단 질문", "남 글", "차단 글");
        assertThat(titles(null, null, "글")).containsExactly("남 글", "차단 글");
        assertThat(titles(OTHER, null, null)).containsExactly("차단 질문", "남 글", "차단 글"); // 남의 차단은 무관
        assertThat(titles(BLOCKED, null, null)).containsExactly("차단 질문", "남 글", "차단 글"); // 한쪽 방향
    }

    @Test
    void 공지_게시판_글과_고정_공지와_글_상세는_차단과_무관하게_보인다() {
        post(blocked, "NOTICE", "운영 공지");
        Long pinned = post(blocked, "FREE", "고정한 글").getId();
        postRepository.pin(pinned, LocalDateTime.now());
        flushAndClear();

        assertThat(titles(VIEWER, "NOTICE", null)).containsExactly("운영 공지");
        assertThat(titles(VIEWER, "NOTICE", "공지")).containsExactly("운영 공지");
        assertThat(titles(VIEWER, "FREE", null)).isEmpty();
        assertThat(postService.findNotices(null, 3)).extracting(PostSummaryResponse::id).containsExactly(pinned);
        assertThat(postService.findById(pinned, null, "127.0.0.1").title()).isEqualTo("고정한 글");
    }

    @Test
    void 차단한_회원의_글_목록에는_공지만_남는다() {
        post(blocked, "FREE", "차단 글");
        post(blocked, "NOTICE", "운영 공지");
        flushAndClear();

        assertThat(postService.findByMember(VIEWER, blocked.getId(), 0, 10).nickname()).isEqualTo("차단된");
        assertThat(postService.findByMember(VIEWER, blocked.getId(), 0, 10).posts().content())
                .extracting(PostSummaryResponse::title).containsExactly("운영 공지");
        assertThat(postService.findByMember(null, blocked.getId(), 0, 10).posts().content())
                .extracting(PostSummaryResponse::title).containsExactly("운영 공지", "차단 글");
    }

    @Test
    void 차단한_회원의_댓글과_답글은_자리를_남기고_가리며_수는_그대로다() {
        Post post = post(other, "FREE", "글");
        Comment top = commentRepository.save(new Comment(post, "차단된 댓글", blocked));
        Comment reply = commentRepository.save(new Comment(post, "차단된 답글", blocked, top));
        Comment otherReply = commentRepository.save(new Comment(post, "남 답글", other, top));
        Comment deleted = commentRepository.save(new Comment(post, "지운 댓글", blocked));
        commentRepository.save(new Comment(post, "답글 있음", other, deleted));
        deleted.markDeleted();
        flushAndClear();

        List<CommentThreadResponse> threads = commentService.findAllByPost(VIEWER, post.getId(), CommentSort.OLDEST, 0, 10).content();
        CommentThreadResponse thread = threads.get(0);
        assertThat(thread.blocked()).isTrue();
        assertThat(thread.content()).isEqualTo("차단한 회원의 댓글입니다.");
        assertThat(thread.author()).isNull();
        assertThat(thread.authorId()).isNull();
        assertThat(thread.replyCount()).isEqualTo(2);
        assertThat(thread.replies()).extracting(CommentResponse::id).containsExactly(reply.getId(), otherReply.getId());
        assertThat(thread.replies()).extracting(CommentResponse::blocked).containsExactly(true, false);
        assertThat(thread.replies().get(1).content()).isEqualTo("남 답글");
        // 삭제 표시가 먼저다
        assertThat(threads.get(1).deleted()).isTrue();
        assertThat(threads.get(1).blocked()).isFalse();
        assertThat(threads.get(1).content()).isEqualTo("삭제된 댓글입니다.");

        List<CommentResponse> replies = commentService.findReplies(VIEWER, top.getId(), 0, 10).content();
        assertThat(replies).extracting(CommentResponse::blocked).containsExactly(true, false);
        assertThat(replies.get(0).content()).isEqualTo("차단한 회원의 댓글입니다.");

        CommentThreadResponse anonymous = commentService.findAllByPost(null, post.getId(), CommentSort.OLDEST, 0, 10).content().get(0);
        assertThat(anonymous.blocked()).isFalse();
        assertThat(anonymous.content()).isEqualTo("차단된 댓글");
        assertThat(anonymous.authorId()).isEqualTo(blocked.getId());
        assertThat(commentService.findReplies(null, top.getId(), 0, 10).content())
                .extracting(CommentResponse::blocked).containsOnly(false);
    }

    @Test
    void 차단한_회원의_댓글과_답글로는_알림이_생기지_않고_다른_회원의_알림은_생긴다() {
        Long myPost = post(viewer, "FREE", "내 글").getId();
        Long myComment = commentService.create(VIEWER, myPost, new CommentCreateRequest("내 댓글", null)).id();

        commentService.create(BLOCKED, myPost, new CommentCreateRequest("댓글", null));
        commentService.create(BLOCKED, myPost, new CommentCreateRequest("답글", myComment));
        assertThat(notificationRepository.count()).isZero();

        commentService.create(OTHER, myPost, new CommentCreateRequest("댓글", null));
        assertThat(notificationRepository.count()).isEqualTo(1);

        // 차단당한 회원은 계속 알림을 받는다(한쪽 방향)
        Long blockedPost = post(blocked, "FREE", "차단된 회원의 글").getId();
        commentService.create(VIEWER, blockedPost, new CommentCreateRequest("댓글", null));
        assertThat(notificationRepository.count()).isEqualTo(2);
    }

    @Test
    void 목록_쿼리_수는_차단_수와_상관없이_일정하다() {
        Post post = post(other, "FREE", "글");
        post(blocked, "FREE", "차단 글");
        Comment top = commentRepository.save(new Comment(post, "댓글", blocked));
        commentRepository.save(new Comment(post, "답글", other, top));
        flushAndClear();

        List<Supplier<Object>> lists = List.of(
                () -> postService.findAll(VIEWER, null, null, null, PostSort.LATEST, 0, 10),
                () -> postService.findAll(VIEWER, "FREE", null, null, PostSort.LATEST, 0, 10),
                () -> postService.findAll(VIEWER, null, "글", null, PostSort.LATEST, 0, 10),
                () -> postService.findAll(VIEWER, "FREE", "글", null, PostSort.LATEST, 0, 10),
                () -> postService.findByMember(VIEWER, other.getId(), 0, 10),
                () -> commentService.findAllByPost(VIEWER, post.getId(), CommentSort.OLDEST, 0, 10),
                () -> commentService.findReplies(VIEWER, top.getId(), 0, 10));
        List<Long> few = lists.stream().map(this::queryCount).toList();

        for (int i = 0; i < 20; i++) {
            Member member = memberRepository.save(new Member("m" + i + "@test.com", "encoded", "회원" + i));
            memberBlockRepository.save(new MemberBlock(viewer, member));
        }
        List<Long> many = lists.stream().map(this::queryCount).toList();

        assertThat(many).isEqualTo(few);
        // 차단 조건은 같은 쿼리의 not exists라 더 읽지 않는다. 비로그인보다 하나 많은 것은 내가 누른 좋아요·스크랩을 한 쿼리로 읽기다(docs/46·50)
        assertThat(queryCount(() -> postService.findAll(null, null, null, null, PostSort.LATEST, 0, 10)))
                .isEqualTo(few.get(0) - 1);
    }

    private long queryCount(Supplier<Object> list) {
        flushAndClear();
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        list.get();
        return statistics.getPrepareStatementCount();
    }
}
