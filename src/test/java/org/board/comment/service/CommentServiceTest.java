package org.board.comment.service;

import org.board.comment.domain.CommentSort;
import org.board.audit.service.AdminAuditLogService;
import org.board.notification.service.MentionNotifier;
import org.board.board.domain.Board;
import org.board.board.repository.BoardRepository;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.board.member.MemberFixtures.verified;

@DataJpaTest
@Import({AdminAuditLogService.class, CommentService.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class CommentServiceTest {

    @Autowired
    BoardRepository boardRepository;

    private Board free() {
        return boardRepository.findByCode("FREE").orElseThrow();
    }

    static final String EMAIL = "writer@test.com";
    static final String OTHER_EMAIL = "other@test.com";

    @Autowired
    CommentService commentService;

    @Autowired
    PostRepository postRepository;

    @Autowired
    MemberRepository memberRepository;

    Long postId;

    @BeforeEach
    void setUp() {
        Member writer = memberRepository.save(verified(new Member(EMAIL, "encoded", "작성자")));
        memberRepository.save(verified(new Member(OTHER_EMAIL, "encoded", "다른사람")));
        postId = postRepository.save(new Post("제목", "본문", writer, free())).getId();
    }

    @Test
    void 작성하면_게시글에_속한_댓글이_생기고_작성자는_회원_닉네임이다() {
        CommentResponse created = commentService.create(EMAIL, postId, new CommentCreateRequest("댓글", null));

        assertThat(created.id()).isNotNull();
        assertThat(created.postId()).isEqualTo(postId);
        assertThat(created.createdAt()).isNotNull();
        assertThat(created.author()).isEqualTo("작성자");
    }

    @Test
    void 목록은_해당_게시글의_댓글만_오래된_순으로_반환한다() {
        Member writer = memberRepository.findByEmail(EMAIL).orElseThrow();
        Long otherPostId = postRepository.save(new Post("다른 글", "본문", writer, free())).getId();
        commentService.create(EMAIL, postId, new CommentCreateRequest("첫째", null));
        commentService.create(EMAIL, otherPostId, new CommentCreateRequest("다른 글 댓글", null));
        commentService.create(EMAIL, postId, new CommentCreateRequest("둘째", null));

        assertThat(commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content())
                .extracting(CommentThreadResponse::content)
                .containsExactly("첫째", "둘째");
    }

    @Test
    void 목록은_페이지로_나눠_오래된_순으로_반환한다() {
        for (int i = 1; i <= 5; i++) {
            commentService.create(EMAIL, postId, new CommentCreateRequest("댓글" + i, null));
        }

        PageResponse<CommentThreadResponse> second = commentService.findAllByPost(null, postId, CommentSort.OLDEST, 1, 2);

        assertThat(second.content()).extracting(CommentThreadResponse::content).containsExactly("댓글3", "댓글4");
        assertThat(second.page()).isEqualTo(1);
        assertThat(second.size()).isEqualTo(2);
        assertThat(second.totalElements()).isEqualTo(5);
        assertThat(second.totalPages()).isEqualTo(3);
    }

    @Test
    void 수정하면_본문이_바뀌고_수정시각이_갱신된다() throws InterruptedException {
        CommentResponse created = commentService.create(EMAIL, postId, new CommentCreateRequest("댓글", null));
        Thread.sleep(10); // 수정시각이 작성시각과 구분되도록

        CommentResponse updated = commentService.update(EMAIL, created.id(), new CommentUpdateRequest("새 댓글"));

        assertThat(updated.content()).isEqualTo("새 댓글");
        assertThat(updated.author()).isEqualTo("작성자");
        assertThat(updated.updatedAt()).isAfter(created.updatedAt());
    }

    @Test
    void 삭제하면_목록에서_사라진다() {
        CommentResponse created = commentService.create(EMAIL, postId, new CommentCreateRequest("댓글", null));

        commentService.delete(EMAIL, created.id());

        assertThat(commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content()).isEmpty();
    }

    @Test
    void 남의_댓글을_수정하면_FORBIDDEN_예외가_나고_내용은_그대로다() {
        CommentResponse created = commentService.create(EMAIL, postId, new CommentCreateRequest("댓글", null));

        assertThatThrownBy(() -> commentService.update(OTHER_EMAIL, created.id(), new CommentUpdateRequest("해킹")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content()).extracting(CommentThreadResponse::content).containsExactly("댓글");
    }

    @Test
    void 없는_회원이_남의_댓글을_삭제하면_UNAUTHORIZED_예외가_나고_댓글은_남는다() {
        CommentResponse created = commentService.create(EMAIL, postId, new CommentCreateRequest("댓글", null));

        assertThatThrownBy(() -> commentService.delete("none@test.com", created.id()))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content()).hasSize(1);
    }

    @Test
    void 남의_댓글을_삭제하면_FORBIDDEN_예외가_나고_댓글은_남는다() {
        CommentResponse created = commentService.create(EMAIL, postId, new CommentCreateRequest("댓글", null));

        assertThatThrownBy(() -> commentService.delete(OTHER_EMAIL, created.id()))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content()).hasSize(1);
    }

    @Test
    void 관리자는_남의_댓글을_삭제할_수_있지만_수정은_FORBIDDEN이다() {
        Member admin = verified(new Member("admin@test.com", "encoded", "관리자"));
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        CommentResponse created = commentService.create(EMAIL, postId, new CommentCreateRequest("댓글", null));

        assertThatThrownBy(() -> commentService.update("admin@test.com", created.id(), new CommentUpdateRequest("바꿈")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content())
                .extracting(CommentThreadResponse::content).containsExactly("댓글");

        commentService.delete("admin@test.com", created.id());

        assertThat(commentService.findAllByPost(null, postId, CommentSort.OLDEST, 0, 10).content()).isEmpty();
    }

    @Test
    void 없는_게시글이면_POST_NOT_FOUND_예외가_난다() {
        assertThatThrownBy(() -> commentService.create(EMAIL, 999L, new CommentCreateRequest("댓글", null)))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
        assertThatThrownBy(() -> commentService.findAllByPost(null, 999L, CommentSort.OLDEST, 0, 10))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
    }

    @Test
    void 없는_댓글이면_COMMENT_NOT_FOUND_예외가_난다() {
        assertThatThrownBy(() -> commentService.update(EMAIL, 999L, new CommentUpdateRequest("댓글")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.COMMENT_NOT_FOUND);
        assertThatThrownBy(() -> commentService.delete(EMAIL, 999L))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.COMMENT_NOT_FOUND);
    }

    @Test
    void 내_댓글_목록은_내_댓글만_최신순으로_게시글_제목과_함께_페이지를_나눈다() {
        for (int i = 1; i <= 12; i++) {
            commentService.create(EMAIL, postId, new CommentCreateRequest("내댓글" + i, null));
            commentService.create(OTHER_EMAIL, postId, new CommentCreateRequest("남의댓글" + i, null));
        }

        PageResponse<MyCommentResponse> first = commentService.findMine(EMAIL, 0, 10);
        PageResponse<MyCommentResponse> second = commentService.findMine(EMAIL, 1, 10);

        assertThat(first.content()).hasSize(10);
        assertThat(first.content().get(0).content()).isEqualTo("내댓글12");
        assertThat(first.content()).allMatch(c -> c.postId().equals(postId) && c.postTitle().equals("제목"));
        assertThat(first.totalElements()).isEqualTo(12);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(second.content()).extracting(MyCommentResponse::content).containsExactly("내댓글2", "내댓글1");
    }

    @Test
    void 쓴_댓글이_없으면_내_댓글_목록이_비어_있다() {
        commentService.create(OTHER_EMAIL, postId, new CommentCreateRequest("남의댓글", null));

        assertThat(commentService.findMine(EMAIL, 0, 10).content()).isEmpty();
    }
}
