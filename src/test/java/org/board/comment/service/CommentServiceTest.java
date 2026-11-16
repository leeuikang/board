package org.board.comment.service;

import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.dto.CommentUpdateRequest;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import({CommentService.class, JpaAuditingConfig.class})
class CommentServiceTest {

    @Autowired
    CommentService commentService;

    @Autowired
    PostRepository postRepository;

    Long postId;

    @BeforeEach
    void setUp() {
        postId = postRepository.save(new Post("제목", "본문", "작성자")).getId();
    }

    @Test
    void 작성하면_게시글에_속한_댓글이_생긴다() {
        CommentResponse created = commentService.create(postId, new CommentCreateRequest("댓글", "작성자"));

        assertThat(created.id()).isNotNull();
        assertThat(created.postId()).isEqualTo(postId);
        assertThat(created.createdAt()).isNotNull();
    }

    @Test
    void 목록은_해당_게시글의_댓글만_오래된_순으로_반환한다() {
        Long otherPostId = postRepository.save(new Post("다른 글", "본문", "작성자")).getId();
        commentService.create(postId, new CommentCreateRequest("첫째", "작성자"));
        commentService.create(otherPostId, new CommentCreateRequest("다른 글 댓글", "작성자"));
        commentService.create(postId, new CommentCreateRequest("둘째", "작성자"));

        assertThat(commentService.findAllByPost(postId))
                .extracting(CommentResponse::content)
                .containsExactly("첫째", "둘째");
    }

    @Test
    void 수정하면_본문이_바뀌고_수정시각이_갱신된다() throws InterruptedException {
        CommentResponse created = commentService.create(postId, new CommentCreateRequest("댓글", "작성자"));
        Thread.sleep(10); // 수정시각이 작성시각과 구분되도록

        CommentResponse updated = commentService.update(created.id(), new CommentUpdateRequest("새 댓글"));

        assertThat(updated.content()).isEqualTo("새 댓글");
        assertThat(updated.author()).isEqualTo("작성자");
        assertThat(updated.updatedAt()).isAfter(created.updatedAt());
    }

    @Test
    void 삭제하면_목록에서_사라진다() {
        CommentResponse created = commentService.create(postId, new CommentCreateRequest("댓글", "작성자"));

        commentService.delete(created.id());

        assertThat(commentService.findAllByPost(postId)).isEmpty();
    }

    @Test
    void 없는_게시글이면_POST_NOT_FOUND_예외가_난다() {
        assertThatThrownBy(() -> commentService.create(999L, new CommentCreateRequest("댓글", "작성자")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
        assertThatThrownBy(() -> commentService.findAllByPost(999L))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
    }

    @Test
    void 없는_댓글이면_COMMENT_NOT_FOUND_예외가_난다() {
        assertThatThrownBy(() -> commentService.update(999L, new CommentUpdateRequest("댓글")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.COMMENT_NOT_FOUND);
        assertThatThrownBy(() -> commentService.delete(999L))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.COMMENT_NOT_FOUND);
    }
}
