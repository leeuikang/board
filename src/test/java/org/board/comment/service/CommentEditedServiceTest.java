package org.board.comment.service;

import jakarta.persistence.EntityManager;
import org.board.audit.service.AdminAuditLogService;
import org.board.board.repository.BoardRepository;
import org.board.comment.domain.Comment;
import org.board.comment.domain.CommentSort;
import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.dto.CommentThreadResponse;
import org.board.comment.dto.CommentUpdateRequest;
import org.board.comment.dto.MyCommentResponse;
import org.board.comment.repository.CommentRepository;
import org.board.global.config.JpaAuditingConfig;
import org.board.member.domain.Member;
import org.board.member.domain.MemberBlock;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.notification.service.MentionNotifier;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 댓글 수정 여부 표시(docs/51). editedAt은 updatedAt으로 계산하므로, 본문 수정 말고는 채워지지 않는지 함께 본다. */
@DataJpaTest
@Import({AdminAuditLogService.class, CommentService.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class CommentEditedServiceTest {

    static final String WRITER = "writer@test.com";
    static final String VIEWER = "viewer@test.com";
    static final LocalDateTime PAST = LocalDateTime.of(2026, 1, 2, 3, 4, 5);

    @Autowired
    CommentService commentService;
    @Autowired
    CommentRepository commentRepository;
    @Autowired
    PostRepository postRepository;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    MemberBlockRepository memberBlockRepository;
    @Autowired
    EntityManager entityManager;

    Member writer;
    Member viewer;
    Post post;
    Long topId;
    Long replyId;

    @BeforeEach
    void setUp() {
        writer = new Member(WRITER, "encoded", "작성자");
        writer.verifyEmail(Instant.now());
        memberRepository.save(writer);
        viewer = memberRepository.save(new Member(VIEWER, "encoded", "나"));
        post = postRepository.save(new Post("제목", "본문", writer, boardRepository.findByCode("FREE").orElseThrow()));
        Comment top = commentRepository.save(new Comment(post, "댓글", writer));
        topId = top.getId();
        replyId = commentRepository.save(new Comment(post, "답글", writer, top)).getId();
        setTimes(PAST, PAST); // 작성 시각을 과거로 돌려, 고친 시각과 늘 구분되게 한다
    }

    private void setTimes(LocalDateTime createdAt, LocalDateTime updatedAt) {
        flushAndClear();
        entityManager.createNativeQuery("update comment set created_at = :createdAt, updated_at = :updatedAt")
                .setParameter("createdAt", createdAt).setParameter("updatedAt", updatedAt).executeUpdate();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private CommentThreadResponse top(String viewerEmail) {
        flushAndClear();
        return commentService.findAllByPost(viewerEmail, post.getId(), CommentSort.OLDEST, 0, 10).content().get(0);
    }

    private CommentResponse reply(String viewerEmail) {
        flushAndClear();
        return commentService.findReplies(viewerEmail, topId, 0, 10).content().get(0);
    }

    @Test
    void 새_댓글과_답글의_작성_응답과_목록은_editedAt이_null이다() {
        CommentResponse created = commentService.create(WRITER, post.getId(), new CommentCreateRequest("새 댓글", null));
        CommentResponse reply = commentService.create(WRITER, post.getId(),
                new CommentCreateRequest("새 답글", created.id()));

        assertThat(created.createdAt()).isNotNull();
        assertThat(created.editedAt()).isNull();
        assertThat(reply.editedAt()).isNull();
        flushAndClear();
        assertThat(commentService.findAllByPost(null, post.getId(), CommentSort.OLDEST, 0, 10).content())
                .hasSize(2).allSatisfy(comment -> {
                    assertThat(comment.editedAt()).isNull();
                    assertThat(comment.replies()).hasSize(1).allSatisfy(r -> assertThat(r.editedAt()).isNull());
                });
    }

    @Test
    void 본문을_고치면_editedAt이_채워지고_다시_고치면_바뀐다() {
        CommentResponse updated = commentService.update(WRITER, topId, new CommentUpdateRequest("고친 댓글"));
        assertThat(updated.editedAt()).isAfter(PAST).isEqualTo(updated.updatedAt());

        LocalDateTime firstEdit = PAST.plusDays(1);
        setTimes(PAST, firstEdit);
        assertThat(top(null).editedAt()).isEqualTo(firstEdit);

        assertThat(commentService.update(WRITER, topId, new CommentUpdateRequest("또 고친 댓글")).editedAt())
                .isAfter(firstEdit);
        assertThat(top(null).editedAt()).isAfter(firstEdit);
    }

    @Test
    void 같은_본문으로_고치면_editedAt은_그대로다() {
        assertThat(commentService.update(WRITER, topId, new CommentUpdateRequest("댓글")).editedAt()).isNull();
        assertThat(top(null).editedAt()).isNull();

        LocalDateTime edited = PAST.plusDays(1);
        setTimes(PAST, edited);
        assertThat(commentService.update(WRITER, topId, new CommentUpdateRequest("댓글")).editedAt()).isEqualTo(edited);
        assertThat(top(null).editedAt()).isEqualTo(edited);
    }

    @Test
    void 답글을_고치면_미리_보기와_답글_목록과_내_댓글_목록에_editedAt이_나온다() {
        commentService.update(WRITER, replyId, new CommentUpdateRequest("고친 답글"));

        LocalDateTime editedAt = reply(null).editedAt();
        assertThat(editedAt).isAfter(PAST);
        CommentThreadResponse top = top(null);
        assertThat(top.editedAt()).isNull();
        assertThat(top.replies()).extracting(CommentResponse::editedAt).containsExactly(editedAt);
        assertThat(commentService.findMine(WRITER, 0, 10).content()) // 최신순: 답글, 댓글
                .extracting(MyCommentResponse::editedAt).containsExactly(editedAt, null);
    }

    @Test
    void 좋아요와_신고_숨김은_editedAt을_바꾸지_않는다() {
        commentService.like(VIEWER, topId);
        assertThat(top(null).likeCount()).isEqualTo(1);
        assertThat(top(null).editedAt()).isNull();
        commentService.unlike(VIEWER, topId);
        assertThat(top(null).editedAt()).isNull();

        commentRepository.hide(topId, LocalDateTime.now());
        assertThat(top(null).hidden()).isTrue();
        assertThat(top(null).editedAt()).isNull();
        commentRepository.unhide(topId);
        assertThat(top(null).hidden()).isFalse();
        assertThat(top(null).editedAt()).isNull();
    }

    @Test
    void 숨김_차단으로_가린_댓글도_editedAt을_그대로_보여_준다() {
        LocalDateTime edited = PAST.plusDays(1);
        setTimes(PAST, edited);

        commentRepository.hide(topId, LocalDateTime.now());
        CommentThreadResponse hidden = top(null);
        assertThat(hidden.author()).isNull();
        assertThat(hidden.editedAt()).isEqualTo(edited);

        memberBlockRepository.save(new MemberBlock(memberRepository.findByEmail(VIEWER).orElseThrow(),
                memberRepository.findByEmail(WRITER).orElseThrow()));
        CommentResponse blocked = reply(VIEWER);
        assertThat(blocked.blocked()).isTrue();
        assertThat(blocked.editedAt()).isEqualTo(edited);
    }

    @Test
    void 삭제_표시된_댓글은_고친_적이_있어도_editedAt이_null이다() {
        commentService.update(WRITER, topId, new CommentUpdateRequest("고친 댓글"));
        commentService.delete(WRITER, topId); // 답글이 있어 삭제 표시만 한다

        CommentThreadResponse deleted = top(null);
        assertThat(deleted.deleted()).isTrue();
        assertThat(deleted.updatedAt()).isAfter(PAST);
        assertThat(deleted.editedAt()).isNull();
    }
}
