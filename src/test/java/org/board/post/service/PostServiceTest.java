package org.board.post.service;

import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostPageResponse;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostUpdateRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import({PostService.class, JpaAuditingConfig.class})
class PostServiceTest {

    @Autowired
    PostService postService;

    @Autowired
    PostRepository postRepository;

    @Autowired
    CommentRepository commentRepository;

    @Test
    void 작성하면_작성시각과_수정시각이_채워진다() {
        PostResponse created = postService.create(new PostCreateRequest("제목", "본문", "작성자"));

        assertThat(created.id()).isNotNull();
        assertThat(created.createdAt()).isNotNull();
        assertThat(created.updatedAt()).isNotNull();
    }

    @Test
    void 목록은_최신순으로_페이지를_나눈다() {
        for (int i = 1; i <= 12; i++) {
            postService.create(new PostCreateRequest("제목" + i, "본문", "작성자"));
        }

        PostPageResponse first = postService.findAll(0, 10);
        PostPageResponse second = postService.findAll(1, 10);

        assertThat(first.content()).hasSize(10);
        assertThat(first.content().get(0).title()).isEqualTo("제목12");
        assertThat(first.totalElements()).isEqualTo(12);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(second.content()).extracting(PostResponse::title).containsExactly("제목2", "제목1");
    }

    @Test
    void 수정하면_제목과_본문이_바뀌고_수정시각이_갱신된다() throws InterruptedException {
        PostResponse created = postService.create(new PostCreateRequest("제목", "본문", "작성자"));
        Thread.sleep(10); // 수정시각이 작성시각과 구분되도록

        PostResponse updated = postService.update(created.id(), new PostUpdateRequest("새 제목", "새 본문"));

        assertThat(updated.title()).isEqualTo("새 제목");
        assertThat(updated.content()).isEqualTo("새 본문");
        assertThat(updated.author()).isEqualTo("작성자");
        assertThat(updated.updatedAt()).isAfter(created.updatedAt());
    }

    @Test
    void 없는_글을_수정하면_POST_NOT_FOUND_예외가_난다() {
        assertThatThrownBy(() -> postService.update(999L, new PostUpdateRequest("제목", "본문")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
    }

    @Test
    void 삭제하면_조회되지_않는다() {
        PostResponse created = postService.create(new PostCreateRequest("제목", "본문", "작성자"));

        postService.delete(created.id());

        assertThatThrownBy(() -> postService.findById(created.id()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 게시글을_삭제하면_댓글도_삭제된다() {
        PostResponse created = postService.create(new PostCreateRequest("제목", "본문", "작성자"));
        Post post = postRepository.findById(created.id()).orElseThrow();
        commentRepository.save(new Comment(post, "댓글1", "작성자"));
        commentRepository.save(new Comment(post, "댓글2", "작성자"));
        PostResponse other = postService.create(new PostCreateRequest("다른 글", "본문", "작성자"));
        commentRepository.save(new Comment(postRepository.findById(other.id()).orElseThrow(), "남는 댓글", "작성자"));

        postService.delete(created.id());
        postRepository.flush();

        assertThat(commentRepository.findAll()).extracting(Comment::getContent).containsExactly("남는 댓글");
        assertThat(postRepository.existsById(created.id())).isFalse();
    }

    @Test
    void 없는_글은_POST_NOT_FOUND_예외가_난다() {
        assertThatThrownBy(() -> postService.findById(999L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
    }
}
