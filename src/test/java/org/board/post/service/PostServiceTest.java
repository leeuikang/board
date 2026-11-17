package org.board.post.service;

import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.post.domain.Post;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostPageResponse;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.repository.PostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import({PostService.class, JpaAuditingConfig.class})
class PostServiceTest {

    static final String EMAIL = "writer@test.com";
    static final String OTHER_EMAIL = "other@test.com";

    @Autowired
    PostService postService;

    @Autowired
    PostRepository postRepository;

    @Autowired
    CommentRepository commentRepository;

    @Autowired
    MemberRepository memberRepository;

    Member writer;

    @BeforeEach
    void setUp() {
        writer = memberRepository.save(new Member(EMAIL, "encoded", "작성자"));
        memberRepository.save(new Member(OTHER_EMAIL, "encoded", "다른사람"));
    }

    @Test
    void 작성하면_작성시각과_수정시각이_채워지고_작성자는_회원_닉네임이다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));

        assertThat(created.id()).isNotNull();
        assertThat(created.createdAt()).isNotNull();
        assertThat(created.updatedAt()).isNotNull();
        assertThat(created.author()).isEqualTo("작성자");
    }

    @Test
    void 없는_회원으로_작성하면_UNAUTHORIZED_예외가_난다() {
        assertThatThrownBy(() -> postService.create("none@test.com", new PostCreateRequest("제목", "본문")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 목록은_최신순으로_페이지를_나눈다() {
        for (int i = 1; i <= 12; i++) {
            postService.create(EMAIL, new PostCreateRequest("제목" + i, "본문"));
        }

        PostPageResponse first = postService.findAll(0, 10);
        PostPageResponse second = postService.findAll(1, 10);

        assertThat(first.content()).hasSize(10);
        assertThat(first.content().get(0).title()).isEqualTo("제목12");
        assertThat(first.content().get(0).author()).isEqualTo("작성자");
        assertThat(first.totalElements()).isEqualTo(12);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(second.content()).extracting(PostResponse::title).containsExactly("제목2", "제목1");
    }

    @Test
    void 수정하면_제목과_본문이_바뀌고_수정시각이_갱신된다() throws InterruptedException {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));
        Thread.sleep(10); // 수정시각이 작성시각과 구분되도록

        PostResponse updated = postService.update(EMAIL, created.id(), new PostUpdateRequest("새 제목", "새 본문"));

        assertThat(updated.title()).isEqualTo("새 제목");
        assertThat(updated.content()).isEqualTo("새 본문");
        assertThat(updated.author()).isEqualTo("작성자");
        assertThat(updated.updatedAt()).isAfter(created.updatedAt());
    }

    @Test
    void 없는_글을_수정하면_POST_NOT_FOUND_예외가_난다() {
        assertThatThrownBy(() -> postService.update(EMAIL, 999L, new PostUpdateRequest("제목", "본문")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
    }

    @Test
    void 남의_글을_수정하면_FORBIDDEN_예외가_나고_내용은_그대로다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));

        assertThatThrownBy(() -> postService.update(OTHER_EMAIL, created.id(), new PostUpdateRequest("해킹", "해킹")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(postService.findById(created.id()).title()).isEqualTo("제목");
    }

    @Test
    void 남의_글을_삭제하면_FORBIDDEN_예외가_나고_글은_남는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));

        assertThatThrownBy(() -> postService.delete(OTHER_EMAIL, created.id()))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(postRepository.existsById(created.id())).isTrue();
    }

    @Test
    void 삭제하면_조회되지_않는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));

        postService.delete(EMAIL, created.id());

        assertThatThrownBy(() -> postService.findById(created.id()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 게시글을_삭제하면_댓글도_삭제된다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));
        Post post = postRepository.findById(created.id()).orElseThrow();
        commentRepository.save(new Comment(post, "댓글1", writer));
        commentRepository.save(new Comment(post, "댓글2", writer));
        PostResponse other = postService.create(EMAIL, new PostCreateRequest("다른 글", "본문"));
        commentRepository.save(new Comment(postRepository.findById(other.id()).orElseThrow(), "남는 댓글", writer));

        postService.delete(EMAIL, created.id());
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
