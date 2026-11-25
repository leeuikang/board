package org.board.post.service;

import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.Role;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.post.domain.Post;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.repository.PostLikeRepository;
import org.board.post.repository.PostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@DataJpaTest
@Import({PostService.class, SecurityEventLogger.class, JpaAuditingConfig.class})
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

        PageResponse<PostSummaryResponse> first = postService.findAll(null, 0, 10);
        PageResponse<PostSummaryResponse> second = postService.findAll(null, 1, 10);

        assertThat(first.content()).hasSize(10);
        assertThat(first.content().get(0).title()).isEqualTo("제목12");
        assertThat(first.content().get(0).author()).isEqualTo("작성자");
        assertThat(first.totalElements()).isEqualTo(12);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(second.content()).extracting(PostSummaryResponse::title).containsExactly("제목2", "제목1");
    }

    @Test
    void 키워드가_제목_또는_본문에_있는_글만_최신순으로_검색된다() {
        postService.create(EMAIL, new PostCreateRequest("스프링 입문", "본문"));
        postService.create(EMAIL, new PostCreateRequest("자바 기초", "본문에 스프링이 나옵니다"));
        postService.create(EMAIL, new PostCreateRequest("JPA", "관계 없는 내용"));
        postService.create(EMAIL, new PostCreateRequest("스프링 시큐리티", "본문"));

        PageResponse<PostSummaryResponse> result = postService.findAll("스프링", 0, 10);

        assertThat(result.content()).extracting(PostSummaryResponse::title)
                .containsExactly("스프링 시큐리티", "자바 기초", "스프링 입문");
        assertThat(result.totalElements()).isEqualTo(3);
        assertThat(result.content().get(0).author()).isEqualTo("작성자");
    }

    @Test
    void 검색은_대소문자를_구분하지_않는다() {
        postService.create(EMAIL, new PostCreateRequest("Spring Boot", "본문"));
        postService.create(EMAIL, new PostCreateRequest("제목", "SPRING 내용"));

        assertThat(postService.findAll("sPrInG", 0, 10).content()).hasSize(2);
    }

    @Test
    void 검색_결과도_페이지로_나뉜다() {
        for (int i = 1; i <= 12; i++) {
            postService.create(EMAIL, new PostCreateRequest("스프링" + i, "본문"));
        }
        postService.create(EMAIL, new PostCreateRequest("다른 글", "본문"));

        PageResponse<PostSummaryResponse> first = postService.findAll("스프링", 0, 10);
        PageResponse<PostSummaryResponse> second = postService.findAll("스프링", 1, 10);

        assertThat(first.content()).hasSize(10);
        assertThat(first.totalElements()).isEqualTo(12);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(second.content()).extracting(PostSummaryResponse::title).containsExactly("스프링2", "스프링1");
    }

    @Test
    void 키워드가_없거나_공백이면_전체_목록을_반환한다() {
        postService.create(EMAIL, new PostCreateRequest("첫째", "본문"));
        postService.create(EMAIL, new PostCreateRequest("둘째", "본문"));

        assertThat(postService.findAll(null, 0, 10).totalElements()).isEqualTo(2);
        assertThat(postService.findAll("", 0, 10).totalElements()).isEqualTo(2);
        assertThat(postService.findAll("   ", 0, 10).totalElements()).isEqualTo(2);
    }

    @Test
    void 일치하는_글이_없으면_빈_페이지를_반환한다() {
        postService.create(EMAIL, new PostCreateRequest("제목", "본문"));

        PageResponse<PostSummaryResponse> result = postService.findAll("없는키워드", 0, 10);

        assertThat(result.content()).isEmpty();
        assertThat(result.totalElements()).isZero();
    }

    @Test
    void 와일드카드_문자는_검색어_그대로_취급한다() {
        postService.create(EMAIL, new PostCreateRequest("100% 보장", "본문"));
        postService.create(EMAIL, new PostCreateRequest("a_b 규칙", "본문"));
        postService.create(EMAIL, new PostCreateRequest("100 보장", "본문"));
        postService.create(EMAIL, new PostCreateRequest("axb 규칙", "본문"));

        assertThat(postService.findAll("100%", 0, 10).content()).extracting(PostSummaryResponse::title)
                .containsExactly("100% 보장");
        assertThat(postService.findAll("a_b", 0, 10).content()).extracting(PostSummaryResponse::title)
                .containsExactly("a_b 규칙");
        assertThat(postService.findAll("%", 0, 10).totalElements()).isEqualTo(1);
    }

    @Test
    void 긴_본문의_뒷부분에_있는_키워드도_검색된다() {
        String content = "가".repeat(2400) + " 스프링 " + "나".repeat(2400); // 5000자 제한 안, 255자보다 훨씬 뒤
        postService.create(EMAIL, new PostCreateRequest("제목", content));

        assertThat(postService.findAll("스프링", 0, 10).totalElements()).isEqualTo(1);
    }

    @Test
    void 이스케이프_문자_느낌표도_검색어_그대로_취급한다() {
        postService.create(EMAIL, new PostCreateRequest("wow! 대박", "본문"));
        postService.create(EMAIL, new PostCreateRequest("wow 대박", "본문"));
        postService.create(EMAIL, new PostCreateRequest("제목", "본문에 a!% 기호"));

        assertThat(postService.findAll("wow!", 0, 10).content()).extracting(PostSummaryResponse::title)
                .containsExactly("wow! 대박");
        assertThat(postService.findAll("a!%", 0, 10).content()).extracting(PostSummaryResponse::title)
                .containsExactly("제목");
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
    void 관리자는_남의_글을_삭제할_수_있지만_수정은_FORBIDDEN이다() {
        Member admin = new Member("admin@test.com", "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));

        assertThatThrownBy(() -> postService.update("admin@test.com", created.id(), new PostUpdateRequest("바꿈", "바꿈")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(postService.findById(created.id()).title()).isEqualTo("제목");

        postService.delete("admin@test.com", created.id());

        assertThat(postRepository.existsById(created.id())).isFalse();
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

    @Test
    void 내_글_목록은_내_글만_최신순으로_페이지를_나눈다() {
        for (int i = 1; i <= 12; i++) {
            postService.create(EMAIL, new PostCreateRequest("내글" + i, "본문"));
            postService.create(OTHER_EMAIL, new PostCreateRequest("남의글" + i, "본문"));
        }

        PageResponse<PostSummaryResponse> first = postService.findMine(EMAIL, 0, 10);
        PageResponse<PostSummaryResponse> second = postService.findMine(EMAIL, 1, 10);

        assertThat(first.content()).hasSize(10);
        assertThat(first.content().get(0).title()).isEqualTo("내글12");
        assertThat(first.content()).allMatch(p -> p.author().equals("작성자"));
        assertThat(first.totalElements()).isEqualTo(12);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(second.content()).extracting(PostSummaryResponse::title).containsExactly("내글2", "내글1");
    }

    @Test
    void 쓴_글이_없으면_내_글_목록이_비어_있다() {
        postService.create(OTHER_EMAIL, new PostCreateRequest("남의글", "본문"));

        PageResponse<PostSummaryResponse> result = postService.findMine(EMAIL, 0, 10);

        assertThat(result.content()).isEmpty();
        assertThat(result.totalElements()).isZero();
    }

    @Autowired
    PostLikeRepository postLikeRepository;

    @Test
    void 좋아요하면_likeCount에_반영되고_취소하면_줄어든다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));
        assertThat(created.likeCount()).isZero();

        postService.like(OTHER_EMAIL, created.id());
        assertThat(postService.findById(created.id()).likeCount()).isEqualTo(1);

        postService.unlike(OTHER_EMAIL, created.id());
        assertThat(postService.findById(created.id()).likeCount()).isZero();
    }

    @Test
    void 같은_회원이_같은_글에_두_번_좋아요해도_한_번만_센다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));

        postService.like(OTHER_EMAIL, created.id());
        postService.like(OTHER_EMAIL, created.id());

        assertThat(postService.findById(created.id()).likeCount()).isEqualTo(1);
    }

    @Test
    void 좋아요하지_않은_글을_취소해도_오류가_없고_다른_회원의_좋아요는_남는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));
        postService.like(EMAIL, created.id());

        postService.unlike(OTHER_EMAIL, created.id());

        assertThat(postService.findById(created.id()).likeCount()).isEqualTo(1);
    }

    @Test
    void 여러_회원의_좋아요는_모두_세고_자기_글에도_할_수_있다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));

        postService.like(EMAIL, created.id());
        postService.like(OTHER_EMAIL, created.id());

        assertThat(postService.findById(created.id()).likeCount()).isEqualTo(2);
    }

    @Test
    void 목록과_내_글_목록과_수정_응답에도_글별_likeCount가_담긴다() {
        PostResponse liked = postService.create(EMAIL, new PostCreateRequest("좋아요 받은 글", "본문"));
        postService.create(EMAIL, new PostCreateRequest("그냥 글", "본문"));
        postService.like(EMAIL, liked.id());
        postService.like(OTHER_EMAIL, liked.id());

        assertThat(postService.findAll(null, 0, 10).content())
                .extracting(PostSummaryResponse::title, PostSummaryResponse::likeCount)
                .containsExactly(tuple("그냥 글", 0L), tuple("좋아요 받은 글", 2L));
        assertThat(postService.findAll("좋아요", 0, 10).content())
                .extracting(PostSummaryResponse::likeCount).containsExactly(2L);
        assertThat(postService.findMine(EMAIL, 0, 10).content())
                .extracting(PostSummaryResponse::likeCount).containsExactly(0L, 2L);
        assertThat(postService.update(EMAIL, liked.id(), new PostUpdateRequest("수정", "본문")).likeCount())
                .isEqualTo(2);
    }

    @Test
    void 게시글을_삭제하면_좋아요도_삭제된다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));
        PostResponse other = postService.create(EMAIL, new PostCreateRequest("다른 글", "본문"));
        postService.like(OTHER_EMAIL, created.id());
        postService.like(OTHER_EMAIL, other.id());

        postService.delete(EMAIL, created.id());
        postRepository.flush();

        assertThat(postLikeRepository.findAll()).extracting(l -> l.getPost().getId()).containsExactly(other.id());
    }

    @Test
    void 없는_글에_좋아요하거나_취소하면_POST_NOT_FOUND_예외가_난다() {
        assertThatThrownBy(() -> postService.like(EMAIL, 999L))
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.POST_NOT_FOUND);
        assertThatThrownBy(() -> postService.unlike(EMAIL, 999L))
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.POST_NOT_FOUND);
    }

    @Test
    void 없는_회원이_좋아요하거나_취소하면_UNAUTHORIZED_예외가_난다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("제목", "본문"));

        assertThatThrownBy(() -> postService.like("none@test.com", created.id()))
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThatThrownBy(() -> postService.unlike("none@test.com", created.id()))
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED);
    }
}
