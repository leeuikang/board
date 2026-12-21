package org.board.comment.service;

import org.board.comment.domain.CommentSort;
import org.board.audit.service.AdminAuditLogService;
import org.board.notification.service.MentionNotifier;
import org.board.board.domain.Board;
import org.board.board.repository.BoardRepository;
import jakarta.persistence.EntityManager;
import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.dto.CommentThreadResponse;
import org.board.comment.dto.CommentUpdateRequest;
import org.board.comment.dto.MyCommentResponse;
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
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.board.member.MemberFixtures.verified;

/** 대댓글(docs/15). */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, CommentService.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class CommentReplyServiceTest {

    @Autowired
    BoardRepository boardRepository;

    private Board free() {
        return boardRepository.findByCode("FREE").orElseThrow();
    }

    static final String EMAIL = "writer@test.com";
    static final String OTHER_EMAIL = "other@test.com";
    static final String ADMIN_EMAIL = "admin@test.com";

    @Autowired
    CommentService commentService;
    @Autowired
    PostRepository postRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    EntityManager entityManager;
    @Autowired
    JdbcTemplate jdbcTemplate;

    Long postId;

    @BeforeEach
    void setUp() {
        Member writer = memberRepository.save(verified(new Member(EMAIL, "encoded", "작성자")));
        memberRepository.save(verified(new Member(OTHER_EMAIL, "encoded", "다른사람")));
        Member admin = verified(new Member(ADMIN_EMAIL, "encoded", "관리자"));
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        postId = postRepository.save(new Post("제목", "본문", writer, free())).getId();
    }

    private CommentResponse comment(String email, Long targetPostId, String content, Long parentId) {
        return commentService.create(email, targetPostId, new CommentCreateRequest(content, parentId));
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    @Test
    void 답글을_달면_부모가_지정되고_목록에서_부모_아래에_오래된_순으로_나온다() {
        CommentResponse parent = comment(EMAIL, postId, "부모", null);
        CommentResponse first = comment(OTHER_EMAIL, postId, "답글1", parent.id());
        comment(EMAIL, postId, "답글2", parent.id());
        comment(EMAIL, postId, "다른 최상위", null);

        assertThat(first.parentId()).isEqualTo(parent.id());
        PageResponse<CommentThreadResponse> list = commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10);
        assertThat(list.totalElements()).isEqualTo(2); // 답글은 최상위 개수에 들지 않는다
        assertThat(list.content()).extracting(CommentThreadResponse::content).containsExactly("부모", "다른 최상위");
        CommentThreadResponse thread = list.content().get(0);
        assertThat(thread.parentId()).isNull();
        assertThat(thread.replyCount()).isEqualTo(2);
        assertThat(thread.replies()).extracting(CommentResponse::content).containsExactly("답글1", "답글2");
        assertThat(thread.replies()).allMatch(r -> r.parentId().equals(parent.id()));
        assertThat(list.content().get(1).replyCount()).isZero();
        assertThat(list.content().get(1).replies()).isEmpty();
    }

    @Test
    void 목록에는_답글_수와_처음_3개만_담고_나머지는_답글_API로_받는다() {
        CommentResponse parent = comment(EMAIL, postId, "부모", null);
        for (int i = 1; i <= 5; i++) {
            comment(EMAIL, postId, "답글" + i, parent.id());
        }

        CommentThreadResponse thread = commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content().get(0);
        assertThat(thread.replyCount()).isEqualTo(5);
        assertThat(thread.replies()).extracting(CommentResponse::content).containsExactly("답글1", "답글2", "답글3");

        PageResponse<CommentResponse> second = commentService.findReplies(null, parent.id(), 1, 2);
        assertThat(second.content()).extracting(CommentResponse::content).containsExactly("답글3", "답글4");
        assertThat(second.totalElements()).isEqualTo(5);
        assertThat(second.totalPages()).isEqualTo(3);
    }

    @Test
    void 답글_API는_없는_댓글이면_404이고_답글이_없거나_답글_id면_빈_페이지다() {
        CommentResponse parent = comment(EMAIL, postId, "부모", null);

        assertThat(commentService.findReplies(null, parent.id(), 0, 10).content()).isEmpty();
        CommentResponse reply = comment(EMAIL, postId, "답글", parent.id());
        assertThat(commentService.findReplies(null, reply.id(), 0, 10).content()).isEmpty(); // 답글의 답글은 없다
        assertThat(errorOf(() -> commentService.findReplies(null, 999L, 0, 10))).isEqualTo(ErrorCode.COMMENT_NOT_FOUND);
    }

    @Test
    void 답글에_단_답글은_최상위_댓글에_붙는다() {
        CommentResponse parent = comment(EMAIL, postId, "부모", null);
        CommentResponse reply = comment(EMAIL, postId, "답글", parent.id());

        CommentResponse nested = comment(OTHER_EMAIL, postId, "답글의 답글", reply.id());

        assertThat(nested.parentId()).isEqualTo(parent.id());
    }

    @Test
    void 다른_글의_댓글을_부모로_지정하면_400이고_없는_부모는_404다() {
        Member writer = memberRepository.findByEmail(EMAIL).orElseThrow();
        Long otherPostId = postRepository.save(new Post("다른 글", "본문", writer, free())).getId();
        CommentResponse foreign = comment(EMAIL, otherPostId, "다른 글 댓글", null);

        assertThat(errorOf(() -> comment(EMAIL, postId, "답글", foreign.id())))
                .isEqualTo(ErrorCode.INVALID_PARENT_COMMENT);
        assertThat(errorOf(() -> comment(EMAIL, postId, "답글", 999L))).isEqualTo(ErrorCode.COMMENT_NOT_FOUND);
    }

    @Test
    void 답글이_없는_댓글은_지워진다() {
        CommentResponse parent = comment(EMAIL, postId, "부모", null);

        commentService.delete(EMAIL, parent.id());

        assertThat(commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content()).isEmpty();
    }

    @Test
    void 답글이_있는_댓글을_지우면_삭제된_댓글입니다로_남고_답글은_그대로다() {
        CommentResponse parent = comment(EMAIL, postId, "비밀 내용", null);
        comment(OTHER_EMAIL, postId, "답글", parent.id());

        commentService.delete(EMAIL, parent.id());

        CommentThreadResponse thread = commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content().get(0);
        assertThat(thread.deleted()).isTrue();
        assertThat(thread.content()).isEqualTo("삭제된 댓글입니다.");
        assertThat(thread.author()).isNull();
        assertThat(thread.replyCount()).isEqualTo(1);
        assertThat(thread.replies()).extracting(CommentResponse::content).containsExactly("답글");
    }

    @Test
    void 삭제_표시된_댓글은_수정과_삭제와_답글_달기가_안_된다() {
        CommentResponse parent = comment(EMAIL, postId, "부모", null);
        CommentResponse reply = comment(OTHER_EMAIL, postId, "답글", parent.id());
        commentService.delete(EMAIL, parent.id());

        assertThat(errorOf(() -> commentService.update(EMAIL, parent.id(), new CommentUpdateRequest("수정"))))
                .isEqualTo(ErrorCode.COMMENT_NOT_FOUND);
        assertThat(errorOf(() -> commentService.delete(EMAIL, parent.id()))).isEqualTo(ErrorCode.COMMENT_NOT_FOUND);
        assertThat(errorOf(() -> comment(OTHER_EMAIL, postId, "새 답글", parent.id())))
                .isEqualTo(ErrorCode.INVALID_PARENT_COMMENT);
        // 삭제된 부모 아래 답글에 답해도 같은 부모에 붙으므로 400이다
        assertThat(errorOf(() -> comment(OTHER_EMAIL, postId, "답글의 답글", reply.id())))
                .isEqualTo(ErrorCode.INVALID_PARENT_COMMENT);
    }

    @Test
    void 관리자가_지워도_답글이_있으면_삭제_표시만_한다() {
        CommentResponse parent = comment(EMAIL, postId, "부모", null);
        comment(OTHER_EMAIL, postId, "답글", parent.id());

        commentService.delete(ADMIN_EMAIL, parent.id());

        CommentThreadResponse thread = commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content().get(0);
        assertThat(thread.deleted()).isTrue();
        assertThat(thread.replies()).hasSize(1);
    }

    @Test
    void 마지막_답글을_지우면_삭제_표시된_부모도_지워진다() {
        CommentResponse parent = comment(EMAIL, postId, "부모", null);
        CommentResponse first = comment(OTHER_EMAIL, postId, "답글1", parent.id());
        CommentResponse second = comment(OTHER_EMAIL, postId, "답글2", parent.id());
        commentService.delete(EMAIL, parent.id());

        commentService.delete(OTHER_EMAIL, first.id());
        assertThat(commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content().get(0).deleted()).isTrue();

        commentService.delete(OTHER_EMAIL, second.id());
        assertThat(commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content()).isEmpty();
        assertThat(jdbcTemplate.queryForObject("select count(*) from comment", Long.class)).isZero();
    }

    @Test
    void 삭제_표시되지_않은_부모는_마지막_답글을_지워도_남는다() {
        CommentResponse parent = comment(EMAIL, postId, "부모", null);
        CommentResponse reply = comment(OTHER_EMAIL, postId, "답글", parent.id());

        commentService.delete(OTHER_EMAIL, reply.id());

        assertThat(commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content())
                .extracting(CommentThreadResponse::content).containsExactly("부모");
    }

    @Test
    void 내_댓글_목록에는_삭제_표시된_댓글이_없고_답글은_parentId를_가진다() {
        CommentResponse parent = comment(EMAIL, postId, "부모", null);
        CommentResponse reply = comment(EMAIL, postId, "내 답글", parent.id());
        comment(OTHER_EMAIL, postId, "남의 답글", parent.id());
        commentService.delete(EMAIL, parent.id());

        PageResponse<MyCommentResponse> mine = commentService.findMine(EMAIL, 0, 10);

        assertThat(mine.content()).extracting(MyCommentResponse::id).containsExactly(reply.id());
        assertThat(mine.content().get(0).parentId()).isEqualTo(parent.id());
    }

    @Test
    void 글을_지우면_답글이_달린_댓글도_DB의_CASCADE로_함께_지워진다() {
        CommentResponse parent = comment(EMAIL, postId, "부모", null);
        comment(OTHER_EMAIL, postId, "답글1", parent.id());
        comment(OTHER_EMAIL, postId, "답글2", parent.id());
        commentService.delete(EMAIL, parent.id()); // 삭제 표시된 부모
        entityManager.flush();
        entityManager.clear();

        postRepository.deleteById(postId);
        entityManager.flush();

        assertThat(jdbcTemplate.queryForObject("select count(*) from comment where post_id = ?",
                Long.class, postId)).isZero();
    }

    @Test
    void 목록_조회의_쿼리_수는_댓글_수와_상관없이_일정하다() {
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        CommentResponse first = comment(EMAIL, postId, "부모0", null);
        comment(OTHER_EMAIL, postId, "답글", first.id());
        long few = queryCount(statistics, null, CommentSort.OLDEST);
        long fewLikes = queryCount(statistics, null, CommentSort.LIKES);

        for (int i = 1; i <= 8; i++) {
            CommentResponse parent = comment(i % 2 == 0 ? EMAIL : OTHER_EMAIL, postId, "부모" + i, null);
            for (int j = 0; j < 5; j++) {
                comment(i % 2 == 0 ? OTHER_EMAIL : EMAIL, postId, "답글" + j, parent.id());
            }
        }
        long many = queryCount(statistics, null, CommentSort.OLDEST);
        long manyLikes = queryCount(statistics, null, CommentSort.LIKES);

        assertThat(many).isEqualTo(few);
        assertThat(manyLikes).isEqualTo(fewLikes); // 좋아요순(docs/48)도 정렬만 달라 같다
    }

    /** 로그인하면 내가 누른 좋아요(docs/44)·차단(docs/30)을 페이지의 댓글 id로 한 번씩만 더 읽는다. */
    @Test
    void 로그인한_회원의_목록_조회도_쿼리_수가_댓글_수와_상관없이_일정하다() {
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        CommentResponse first = comment(EMAIL, postId, "부모0", null);
        CommentResponse firstReply = comment(OTHER_EMAIL, postId, "답글", first.id());
        commentService.like(OTHER_EMAIL, first.id());
        commentService.like(OTHER_EMAIL, firstReply.id());
        long few = queryCount(statistics, OTHER_EMAIL, CommentSort.OLDEST);
        long fewLikes = queryCount(statistics, OTHER_EMAIL, CommentSort.LIKES);

        for (int i = 1; i <= 8; i++) {
            CommentResponse parent = comment(i % 2 == 0 ? EMAIL : OTHER_EMAIL, postId, "부모" + i, null);
            commentService.like(OTHER_EMAIL, parent.id());
            for (int j = 0; j < 5; j++) {
                CommentResponse reply = comment(i % 2 == 0 ? OTHER_EMAIL : EMAIL, postId, "답글" + j, parent.id());
                commentService.like(OTHER_EMAIL, reply.id());
            }
        }
        long many = queryCount(statistics, OTHER_EMAIL, CommentSort.OLDEST);
        long manyLikes = queryCount(statistics, OTHER_EMAIL, CommentSort.LIKES);

        assertThat(many).isEqualTo(few);
        assertThat(manyLikes).isEqualTo(fewLikes); // 좋아요순(docs/48)도 정렬만 달라 같다
    }

    private long queryCount(Statistics statistics, String viewerEmail, CommentSort sort) {
        entityManager.flush();
        entityManager.clear();
        statistics.clear();
        PageResponse<CommentThreadResponse> list = commentService.findAllByPost(viewerEmail, postId, sort, 0, 10);
        assertThat(list.content()).isNotEmpty();
        return statistics.getPrepareStatementCount();
    }
}
