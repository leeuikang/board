package org.board.comment.service;

import jakarta.persistence.EntityManager;
import org.board.audit.service.AdminAuditLogService;
import org.board.board.repository.BoardRepository;
import org.board.comment.domain.Comment;
import org.board.comment.domain.CommentSort;
import org.board.comment.dto.CommentResponse;
import org.board.comment.dto.CommentThreadResponse;
import org.board.comment.repository.CommentRepository;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.dto.PageResponse;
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

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 댓글 좋아요순 정렬(docs/48). */
@DataJpaTest
@Import({AdminAuditLogService.class, CommentService.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class CommentLikeSortServiceTest {

    static final String VIEWER = "viewer@test.com";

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

    @BeforeEach
    void setUp() {
        writer = memberRepository.save(new Member("writer@test.com", "encoded", "작성자"));
        viewer = memberRepository.save(new Member(VIEWER, "encoded", "나"));
        post = postRepository.save(new Post("제목", "본문", writer, boardRepository.findByCode("FREE").orElseThrow()));
    }

    private Comment comment(String content, long likes) {
        return reply(null, content, likes);
    }

    private Comment reply(Comment parent, String content, long likes) {
        Comment saved = commentRepository.save(parent == null ? new Comment(post, content, writer)
                : new Comment(post, content, writer, parent));
        commentRepository.addLikeCount(saved.getId(), likes);
        return saved;
    }

    private PageResponse<CommentThreadResponse> list(String viewerEmail, CommentSort sort, int page, int size) {
        entityManager.flush();
        entityManager.clear();
        return commentService.findAllByPost(viewerEmail, post.getId(), sort, page, size);
    }

    @Test
    void 좋아요순은_좋아요_수_순이고_같으면_최신_댓글이_먼저다() {
        Long one = comment("하나", 1).getId();
        Long three = comment("셋", 3).getId();
        Long threeLater = comment("셋 나중", 3).getId();
        Long zero = comment("없음", 0).getId();

        assertThat(list(null, CommentSort.LIKES, 0, 10).content()).extracting(CommentThreadResponse::id)
                .containsExactly(threeLater, three, one, zero);
        // 좋아요 수가 바뀌지 않는 동안에는 페이지를 넘겨도 이어진다
        PageResponse<CommentThreadResponse> second = list(null, CommentSort.LIKES, 1, 2);
        assertThat(second.content()).extracting(CommentThreadResponse::id).containsExactly(one, zero);
        assertThat(second.totalElements()).isEqualTo(4);
    }

    @Test
    void 오래된_순은_지금과_같다() {
        Long first = comment("먼저", 0).getId();
        Long second = comment("나중", 5).getId();

        assertThat(list(null, CommentSort.OLDEST, 0, 10).content()).extracting(CommentThreadResponse::id)
                .containsExactly(first, second);
    }

    @Test
    void 삭제_표시된_댓글은_좋아요가_많아도_맨_뒤이고_숨김_차단_댓글은_좋아요_수_자리에_남는다() {
        Comment deleted = comment("지운 댓글", 0);
        reply(deleted, "남은 답글", 0);
        deleted.markDeleted();
        Comment deletedLater = comment("나중에 지운 댓글", 0); // 삭제 표시끼리는 좋아요 수 → 최신 순
        reply(deletedLater, "남은 답글", 0);
        deletedLater.markDeleted();
        entityManager.flush(); // 엔티티 갱신이 좋아요 수(일괄 갱신)를 덮어쓰지 않게 먼저 반영한다
        commentRepository.addLikeCount(deleted.getId(), 9);
        commentRepository.addLikeCount(deletedLater.getId(), 2);
        Long hidden = comment("숨긴 댓글", 5).getId();
        commentRepository.hide(hidden, LocalDateTime.now()); // 영속성 컨텍스트를 비워 이후 flush가 아무것도 덮어쓰지 않는다
        Member blocked = memberRepository.save(new Member("blocked@test.com", "encoded", "차단"));
        memberBlockRepository.save(new MemberBlock(viewer, blocked));
        Comment byBlocked = commentRepository.save(new Comment(post, "차단한 회원의 댓글", blocked));
        commentRepository.addLikeCount(byBlocked.getId(), 3);
        Long plain = comment("보통", 1).getId();

        PageResponse<CommentThreadResponse> page = list(VIEWER, CommentSort.LIKES, 0, 10);

        assertThat(page.content()).extracting(CommentThreadResponse::id)
                .containsExactly(hidden, byBlocked.getId(), plain, deleted.getId(), deletedLater.getId());
        assertThat(page.content().get(0).hidden()).isTrue();
        assertThat(page.content().get(1).blocked()).isTrue();
        CommentThreadResponse last = page.content().get(3);
        assertThat(last.deleted()).isTrue();
        assertThat(last.likeCount()).isEqualTo(9); // 수는 그대로 보인다(docs/37)
    }

    @Test
    void 좋아요순에서도_답글_수_미리_보기_순서_liked가_그대로다() {
        Comment top = comment("부모", 2);
        for (int i = 1; i <= 4; i++) {
            reply(top, "답글" + i, 5 - i); // 좋아요가 많은 답글이 먼저 달렸지만 미리 보기는 오래된 순
        }
        Comment other = comment("다른 댓글", 7);
        commentService.like(VIEWER, top.getId());

        PageResponse<CommentThreadResponse> page = list(VIEWER, CommentSort.LIKES, 0, 10);

        assertThat(page.content()).extracting(CommentThreadResponse::id).containsExactly(other.getId(), top.getId());
        CommentThreadResponse thread = page.content().get(1);
        assertThat(thread.replyCount()).isEqualTo(4);
        assertThat(thread.replies()).extracting(CommentResponse::content).containsExactly("답글1", "답글2", "답글3");
        assertThat(thread.liked()).isTrue();
        assertThat(page.content().get(0).liked()).isFalse();
    }
}
