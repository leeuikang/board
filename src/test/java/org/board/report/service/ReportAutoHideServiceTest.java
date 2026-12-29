package org.board.report.service;

import jakarta.persistence.EntityManager;
import org.board.comment.domain.CommentSort;
import org.board.attachment.service.AttachmentService;
import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.notification.service.MentionNotifier;
import org.board.notification.service.ReportProcessedNotifier;
import org.board.board.repository.BoardRepository;
import org.board.comment.domain.Comment;
import org.board.comment.dto.CommentResponse;
import org.board.comment.dto.CommentThreadResponse;
import org.board.comment.dto.CommentUpdateRequest;
import org.board.comment.dto.MyCommentResponse;
import org.board.comment.repository.CommentRepository;
import org.board.comment.service.CommentService;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.MemberBlock;
import org.board.member.domain.Role;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.poll.service.PollService;
import org.board.post.domain.Bookmark;
import org.board.post.domain.Post;
import org.board.post.domain.PostSort;
import org.board.post.dto.BookmarkedPostResponse;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.repository.BookmarkRepository;
import org.board.post.repository.PostRepository;
import org.board.post.service.BookmarkService;
import org.board.post.service.PostService;
import org.board.post.service.ViewCountDeduplicator;
import org.board.report.domain.ReportReason;
import org.board.report.dto.ReportCreateRequest;
import org.board.report.dto.ReportedCommentResponse;
import org.board.report.dto.ReportedPostResponse;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.board.member.MemberFixtures.verified;

/**
 * 신고 자동 숨김(docs/33). 기준(application.properties): 가입한 지 7일이 지난 회원의 처리되지 않은 신고 5개.
 */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, ReportService.class, PostService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, CommentService.class,
        BookmarkService.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, ReportProcessedNotifier.class, JpaAuditingConfig.class})
class ReportAutoHideServiceTest {

    static final String WRITER = "writer@test.com";
    static final String ADMIN = "admin@test.com";
    static final String VIEWER = "viewer@test.com";
    static final int THRESHOLD = 5;

    @Autowired
    ReportService reportService;
    @Autowired
    PostService postService;
    @Autowired
    CommentService commentService;
    @Autowired
    BookmarkService bookmarkService;
    @Autowired
    PostRepository postRepository;
    @Autowired
    CommentRepository commentRepository;
    @Autowired
    BookmarkRepository bookmarkRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    MemberBlockRepository memberBlockRepository;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    EntityManager entityManager;

    Member writer;
    Member admin;
    Member viewer;
    /** 가입한 지 7일이 지난 회원들. 신고가 센다. */
    List<String> reporters = new ArrayList<>();
    int nextReporter;

    @BeforeEach
    void setUp() {
        writer = memberRepository.save(verified(new Member(WRITER, "encoded", "작성자")));
        admin = verified(new Member(ADMIN, "encoded", "관리자"));
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        viewer = memberRepository.save(verified(new Member(VIEWER, "encoded", "보는 사람")));
        for (int i = 0; i < 12; i++) {
            reporters.add(joined("reporter" + i + "@test.com", 8));
        }
        flushAndClear();
    }

    /** daysAgo일 전에 가입한 회원. */
    private String joined(String email, int daysAgo) {
        Member member = memberRepository.save(verified(new Member(email, "encoded", email)));
        entityManager.flush();
        entityManager.createNativeQuery("update member set created_at = ? where id = ?")
                .setParameter(1, LocalDateTime.now().minusDays(daysAgo))
                .setParameter(2, member.getId())
                .executeUpdate();
        return email;
    }

    private Post post(Member member, String title) {
        return postRepository.save(new Post(title, "본문", member, boardRepository.findByCode("FREE").orElseThrow()));
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private static ReportCreateRequest spam() {
        return new ReportCreateRequest(ReportReason.SPAM, null);
    }

    private void reportPost(Long postId, int times) {
        for (int i = 0; i < times; i++) {
            reportService.report(reporters.get(nextReporter++), postId, spam());
        }
    }

    private void reportComment(Long commentId, int times) {
        for (int i = 0; i < times; i++) {
            reportService.reportComment(reporters.get(nextReporter++), commentId, spam());
        }
    }

    private boolean postHidden(Long id) {
        flushAndClear();
        return postRepository.findById(id).orElseThrow().isHidden();
    }

    private boolean commentHidden(Long id) {
        flushAndClear();
        return commentRepository.findById(id).orElseThrow().isHidden();
    }

    private List<Long> listIds(String viewerEmail) {
        return postService.findAll(viewerEmail, null, null, null, PostSort.LATEST, 0, 10).content().stream()
                .map(PostSummaryResponse::id).toList();
    }

    @Test
    void 기준_수에_이르면_글이_목록_검색_회원_글_목록_고정_공지_스크랩_목록에서_빠진다() {
        Post target = post(writer, "신고된 글");
        Long other = post(writer, "다른 글").getId();
        postRepository.pin(target.getId(), LocalDateTime.now());
        bookmarkRepository.save(new Bookmark(postRepository.findById(target.getId()).orElseThrow(), viewer));
        flushAndClear();
        LocalDateTime updatedAt = postRepository.findById(target.getId()).orElseThrow().getUpdatedAt();

        reportPost(target.getId(), THRESHOLD - 1);
        assertThat(postHidden(target.getId())).isFalse();
        assertThat(listIds(null)).containsExactly(other, target.getId());

        reportPost(target.getId(), 1);
        assertThat(postHidden(target.getId())).isTrue();
        assertThat(postRepository.findById(target.getId()).orElseThrow().getUpdatedAt()).isEqualTo(updatedAt);

        // 작성자 본인·관리자에게도 공개 목록에서는 빠진다
        for (String email : new String[]{null, VIEWER, WRITER, ADMIN}) {
            assertThat(listIds(email)).containsExactly(other);
            assertThat(postService.findAll(email, "FREE", null, null, PostSort.LATEST, 0, 10).content())
                    .extracting(PostSummaryResponse::id).containsExactly(other);
            assertThat(postService.findAll(email, null, "글", null, PostSort.LATEST, 0, 10).content())
                    .extracting(PostSummaryResponse::id).containsExactly(other);
            assertThat(postService.findAll(email, "FREE", "글", null, PostSort.LATEST, 0, 10).content())
                    .extracting(PostSummaryResponse::id).containsExactly(other);
            assertThat(postService.findByMember(email, writer.getId(), 0, 10).posts().content())
                    .extracting(PostSummaryResponse::id).containsExactly(other);
        }
        assertThat(postService.findAll(null, null, null, null, PostSort.LATEST, 0, 10).totalElements()).isEqualTo(1);
        assertThat(postService.findNotices(null, 3)).isEmpty();
        assertThat(bookmarkService.findMine(VIEWER, 0, 10).content()).isEmpty();

        // 작성자 본인의 내 글 목록에는 hidden과 함께 나온다
        assertThat(postService.findMine(WRITER, 0, 10).content())
                .extracting(PostSummaryResponse::id, PostSummaryResponse::hidden)
                .containsExactly(tuple(other, false),
                        tuple(target.getId(), true));
    }

    @Test
    void 숨긴_글의_상세는_다른_사람에게_가리고_작성자_본인과_관리자에게는_그대로_보인다() {
        Long id = post(writer, "신고된 글").getId();
        reportPost(id, THRESHOLD);
        flushAndClear();

        for (String email : new String[]{null, VIEWER}) {
            PostResponse masked = postService.findById(id, email, "127.0.0.1");
            assertThat(masked.hidden()).isTrue();
            assertThat(masked.title()).isEqualTo("신고로 숨겨진 글입니다.");
            assertThat(masked.content()).isEqualTo("신고로 숨겨진 글입니다.");
        }
        for (String email : new String[]{WRITER, ADMIN}) {
            PostResponse shown = postService.findById(id, email, "127.0.0.1");
            assertThat(shown.hidden()).isTrue();
            assertThat(shown.title()).isEqualTo("신고된 글");
            assertThat(shown.content()).isEqualTo("본문");
        }
    }

    @Test
    void 숨긴_글은_신고가_처리될_때까지_작성자가_고칠_수_없다() { // (42 이후) 전에는 고쳐도 숨김만 그대로였다
        Long id = post(writer, "신고된 글").getId();
        reportPost(id, THRESHOLD);
        flushAndClear();

        assertThatThrownBy(() -> postService.update(WRITER, id, new PostUpdateRequest(null, "고친 글", "고친 본문")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.REPORTED_POST_LOCKED);
        assertThat(postHidden(id)).isTrue();
    }

    @Test
    void 가입한_지_7일이_지나지_않은_회원의_신고는_세지_않는다() {
        Long id = post(writer, "신고된 글").getId();
        reportService.report(joined("new1@test.com", 6), id, spam());
        reportService.report(joined("new2@test.com", 0), id, spam());
        reportPost(id, THRESHOLD - 1);
        assertThat(postHidden(id)).isFalse();

        reportPost(id, 1);
        assertThat(postHidden(id)).isTrue();
    }

    @Test
    void 관리자의_글과_댓글은_숨기지_않고_신고는_쌓인다() {
        Post adminPost = post(admin, "운영 글");
        Long commentId = commentRepository.save(new Comment(adminPost, "운영 댓글", admin)).getId();
        flushAndClear();

        reportPost(adminPost.getId(), THRESHOLD + 1);
        reportComment(commentId, THRESHOLD + 1);

        assertThat(postHidden(adminPost.getId())).isFalse();
        assertThat(commentHidden(commentId)).isFalse();
        assertThat(reportService.findPending(ADMIN, 0, 10).content())
                .extracting(ReportedPostResponse::reportCount, ReportedPostResponse::hidden)
                .containsExactly(tuple((long) THRESHOLD + 1, false));
    }

    @Test
    void 관리자가_기각하면_숨김이_풀리고_기각된_신고는_다시_세지_않는다() {
        Long id = post(writer, "신고된 글").getId();
        String first = reporters.get(0);
        reportPost(id, THRESHOLD);
        assertThat(reportService.findPending(ADMIN, 0, 10).content())
                .extracting(ReportedPostResponse::hidden).containsExactly(true);

        reportService.dismiss(ADMIN, id);
        assertThat(postHidden(id)).isFalse();
        assertThat(listIds(null)).containsExactly(id);

        // 이미 신고한 회원은 다시 신고할 수 없고, 새 회원의 신고는 1부터 센다
        assertThatThrownBy(() -> reportService.report(first, id, spam()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.ALREADY_REPORTED);
        reportPost(id, THRESHOLD - 1);
        assertThat(postHidden(id)).isFalse();
        reportPost(id, 1);
        assertThat(postHidden(id)).isTrue();
    }

    @Test
    void 댓글이_숨겨지면_자리를_남기고_가리며_작성자와_관리자에게는_보이고_수는_그대로다() {
        Post post = post(viewer, "글");
        Comment top = commentRepository.save(new Comment(post, "신고된 댓글", writer));
        Comment reply = commentRepository.save(new Comment(post, "신고된 답글", writer, top));
        commentRepository.save(new Comment(post, "멀쩡한 답글", viewer, top));
        postRepository.addCommentCount(post.getId(), 3);
        flushAndClear();

        reportComment(top.getId(), THRESHOLD - 1);
        assertThat(commentHidden(top.getId())).isFalse();
        reportComment(top.getId(), 1);
        reportComment(reply.getId(), THRESHOLD);
        assertThat(commentHidden(top.getId())).isTrue();

        for (String email : new String[]{null, VIEWER}) {
            CommentThreadResponse thread = commentService.findAllByPost(email, post.getId(), CommentSort.OLDEST, 0, 10).content().get(0);
            assertThat(thread.hidden()).isTrue();
            assertThat(thread.content()).isEqualTo("신고로 숨겨진 댓글입니다.");
            assertThat(thread.author()).isNull();
            assertThat(thread.authorId()).isNull();
            assertThat(thread.replyCount()).isEqualTo(2);
            assertThat(thread.replies()).extracting(CommentResponse::hidden).containsExactly(true, false);
            assertThat(thread.replies()).extracting(CommentResponse::content)
                    .containsExactly("신고로 숨겨진 댓글입니다.", "멀쩡한 답글");
            assertThat(commentService.findReplies(email, top.getId(), 0, 10).content())
                    .extracting(CommentResponse::content).containsExactly("신고로 숨겨진 댓글입니다.", "멀쩡한 답글");
        }
        for (String email : new String[]{WRITER, ADMIN}) {
            CommentThreadResponse thread = commentService.findAllByPost(email, post.getId(), CommentSort.OLDEST, 0, 10).content().get(0);
            assertThat(thread.hidden()).isTrue();
            assertThat(thread.content()).isEqualTo("신고된 댓글");
            assertThat(thread.authorId()).isEqualTo(writer.getId());
            assertThat(thread.replies()).extracting(CommentResponse::content).containsExactly("신고된 답글", "멀쩡한 답글");
        }
        assertThat(postRepository.findById(post.getId()).orElseThrow().getCommentCount()).isEqualTo(3);

        // 작성자 본인의 내 댓글 목록에는 hidden과 함께 그대로 나온다
        assertThat(commentService.findMine(WRITER, 0, 10).content())
                .extracting(MyCommentResponse::content, MyCommentResponse::hidden)
                .containsExactly(tuple("신고된 답글", true),
                        tuple("신고된 댓글", true));
        assertThat(reportService.findPendingComments(ADMIN, 0, 10).content())
                .extracting(ReportedCommentResponse::hidden).containsOnly(true);

        // 신고가 처리될 때까지 작성자는 고칠 수 없고(docs/42), 기각하면 숨김이 풀리고 다시 고칠 수 있다
        assertThatThrownBy(() -> commentService.update(WRITER, top.getId(), new CommentUpdateRequest("고친 댓글")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.REPORTED_COMMENT_LOCKED);
        assertThat(commentHidden(top.getId())).isTrue();

        reportService.dismissComment(ADMIN, top.getId());
        assertThat(commentHidden(top.getId())).isFalse();
        commentService.update(WRITER, top.getId(), new CommentUpdateRequest("고친 댓글"));
        assertThat(commentService.findAllByPost(VIEWER, post.getId(), CommentSort.OLDEST, 0, 10).content().get(0).content())
                .isEqualTo("고친 댓글");
    }

    @Test
    void 삭제_표시가_숨김보다_먼저이고_숨김이_차단보다_먼저다() {
        Post post = post(viewer, "글");
        Comment deleted = commentRepository.save(new Comment(post, "지울 댓글", writer));
        commentRepository.save(new Comment(post, "답글", viewer, deleted));
        Comment hiddenAndBlocked = commentRepository.save(new Comment(post, "숨기고 차단한 댓글", writer));
        memberBlockRepository.save(new MemberBlock(memberRepository.findByEmail(ADMIN).orElseThrow(), writer));
        flushAndClear();
        reportComment(deleted.getId(), THRESHOLD);
        reportComment(hiddenAndBlocked.getId(), THRESHOLD);
        commentService.delete(ADMIN, deleted.getId()); // 신고된 댓글은 관리자가 지운다(docs/42). 답글이 있어 삭제 표시만 된다
        memberBlockRepository.save(new MemberBlock(memberRepository.findByEmail(VIEWER).orElseThrow(),
                memberRepository.findByEmail(WRITER).orElseThrow()));
        flushAndClear();

        List<CommentThreadResponse> threads = commentService.findAllByPost(VIEWER, post.getId(), CommentSort.OLDEST, 0, 10).content();
        assertThat(threads.get(0).deleted()).isTrue();
        assertThat(threads.get(0).hidden()).isFalse();
        assertThat(threads.get(0).content()).isEqualTo("삭제된 댓글입니다.");
        assertThat(threads.get(1).hidden()).isTrue();
        assertThat(threads.get(1).blocked()).isFalse();
        assertThat(threads.get(1).content()).isEqualTo("신고로 숨겨진 댓글입니다.");

        // 숨긴 댓글을 볼 수 있는 관리자가 작성자를 차단했으면 차단으로 가린다
        CommentThreadResponse forAdmin = commentService.findAllByPost(ADMIN, post.getId(), CommentSort.OLDEST, 0, 10).content().get(1);
        assertThat(forAdmin.hidden()).isTrue();
        assertThat(forAdmin.blocked()).isTrue();
        assertThat(forAdmin.content()).isEqualTo("차단한 회원의 댓글입니다.");
    }

    @Test
    void 목록_쿼리_수는_숨긴_글이_있어도_바뀌지_않고_댓글_목록은_남의_숨긴_댓글이_있을_때만_1번_는다() {
        Post visible = post(writer, "글");
        Post hiddenPost = post(writer, "숨길 글");
        Long hidden = hiddenPost.getId();
        Comment top = commentRepository.save(new Comment(visible, "댓글", writer));
        commentRepository.save(new Comment(visible, "답글", writer, top));
        commentRepository.save(new Comment(visible, "답글2", writer, top));
        commentRepository.save(new Comment(hiddenPost, "숨길 글의 내 댓글", viewer));
        bookmarkRepository.save(new Bookmark(visible, viewer));
        postRepository.pin(visible.getId(), LocalDateTime.now());
        flushAndClear();

        List<Supplier<Object>> lists = List.of(
                () -> postService.findAll(VIEWER, null, null, null, PostSort.LATEST, 0, 10),
                () -> postService.findAll(VIEWER, "FREE", null, null, PostSort.LATEST, 0, 10),
                () -> postService.findAll(VIEWER, null, "글", null, PostSort.LATEST, 0, 10),
                () -> postService.findAll(VIEWER, "FREE", "글", null, PostSort.LATEST, 0, 10),
                () -> postService.findByMember(VIEWER, writer.getId(), 0, 10),
                () -> postService.findNotices(null, 3),
                () -> postService.findMine(WRITER, 0, 10),
                () -> bookmarkService.findMine(VIEWER, 0, 10),
                () -> commentService.findMine(VIEWER, 0, 10),
                () -> commentService.findAllByPost(VIEWER, visible.getId(), CommentSort.OLDEST, 0, 10),
                () -> commentService.findReplies(VIEWER, top.getId(), 0, 10));
        List<Long> before = lists.stream().map(this::queryCount).toList();

        reportPost(hidden, THRESHOLD);
        assertThat(postHidden(hidden)).isTrue();
        assertThat(lists.stream().map(this::queryCount).toList()).isEqualTo(before);

        // 남의 숨긴 댓글이 화면에 있으면 관리자인지 한 번 읽는다(숨긴 댓글 수와 무관)
        for (Comment comment : commentRepository.findAll()) {
            if (comment.getPost().getId().equals(visible.getId())) { // 최상위 댓글과 답글 2개
                nextReporter = 0;
                reportComment(comment.getId(), THRESHOLD);
            }
        }
        List<Long> commentLists = lists.subList(9, 11).stream().map(this::queryCount).toList();
        assertThat(commentLists).containsExactly(before.get(9) + 1, before.get(10) + 1);
        // 모두 내 댓글이면 읽지 않는다
        assertThat(queryCount(() -> commentService.findAllByPost(WRITER, visible.getId(), CommentSort.OLDEST, 0, 10)))
                .isEqualTo(before.get(9));
    }

    @Test
    void 내_댓글_목록에서_댓글을_단_글이_숨겨졌고_내_글이_아니면_글_제목을_가린다() {
        Post others = post(writer, "남의 글");
        Post mine = post(viewer, "내 글");
        commentRepository.save(new Comment(others, "남의 글에 단 댓글", viewer));
        commentRepository.save(new Comment(mine, "내 글에 단 댓글", viewer));
        flushAndClear();
        reportPost(others.getId(), THRESHOLD);
        reportPost(mine.getId(), THRESHOLD);

        assertThat(commentService.findMine(VIEWER, 0, 10).content())
                .extracting(MyCommentResponse::postTitle, MyCommentResponse::content)
                .containsExactly(tuple("내 글", "내 글에 단 댓글"), tuple("신고로 숨겨진 글입니다.", "남의 글에 단 댓글"));
    }

    private long queryCount(Supplier<Object> list) {
        flushAndClear();
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        list.get();
        return statistics.getPrepareStatementCount();
    }
}
