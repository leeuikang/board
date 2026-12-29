package org.board.post.service;

import jakarta.persistence.EntityManager;
import org.board.attachment.service.AttachmentService;
import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.notification.service.MentionNotifier;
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
import org.board.member.service.WriteRateLimiter;
import org.board.poll.service.PollService;
import org.board.post.domain.Post;
import org.board.post.domain.PostSort;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostRevisionResponse;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.repository.PostLikeRepository;
import org.board.post.repository.PostRepository;
import org.board.post.repository.PostRevisionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.board.member.MemberFixtures.verified;

@DataJpaTest
@Import({AdminAuditLogService.class, PostService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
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

    @Autowired
    PostRevisionRepository postRevisionRepository;

    Member writer;

    @BeforeEach
    void setUp() {
        writer = memberRepository.save(verified(new Member(EMAIL, "encoded", "작성자")));
        memberRepository.save(verified(new Member(OTHER_EMAIL, "encoded", "다른사람")));
    }

    @Test
    void 작성하면_작성시각과_수정시각이_채워지고_작성자는_회원_닉네임이다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        assertThat(created.id()).isNotNull();
        assertThat(created.createdAt()).isNotNull();
        assertThat(created.updatedAt()).isNotNull();
        assertThat(created.author()).isEqualTo("작성자");
    }

    @Test
    void 없는_회원으로_작성하면_UNAUTHORIZED_예외가_난다() {
        assertThatThrownBy(() -> postService.create("none@test.com", new PostCreateRequest("FREE", "제목", "본문")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 목록은_최신순으로_페이지를_나눈다() {
        for (int i = 1; i <= 12; i++) {
            postService.create(EMAIL, new PostCreateRequest("FREE", "제목" + i, "본문"));
        }

        PageResponse<PostSummaryResponse> first = postService.findAll(null, null, null, null, PostSort.LATEST, 0, 10);
        PageResponse<PostSummaryResponse> second = postService.findAll(null, null, null, null, PostSort.LATEST, 1, 10);

        assertThat(first.content()).hasSize(10);
        assertThat(first.content().get(0).title()).isEqualTo("제목12");
        assertThat(first.content().get(0).author()).isEqualTo("작성자");
        assertThat(first.totalElements()).isEqualTo(12);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(second.content()).extracting(PostSummaryResponse::title).containsExactly("제목2", "제목1");
    }

    @Test
    void 키워드가_제목_또는_본문에_있는_글만_최신순으로_검색된다() {
        postService.create(EMAIL, new PostCreateRequest("FREE", "스프링 입문", "본문"));
        postService.create(EMAIL, new PostCreateRequest("FREE", "자바 기초", "본문에 스프링이 나옵니다"));
        postService.create(EMAIL, new PostCreateRequest("FREE", "JPA", "관계 없는 내용"));
        postService.create(EMAIL, new PostCreateRequest("FREE", "스프링 시큐리티", "본문"));

        PageResponse<PostSummaryResponse> result = postService.findAll(null, null, "스프링", null, PostSort.LATEST, 0, 10);

        assertThat(result.content()).extracting(PostSummaryResponse::title)
                .containsExactly("스프링 시큐리티", "자바 기초", "스프링 입문");
        assertThat(result.totalElements()).isEqualTo(3);
        assertThat(result.content().get(0).author()).isEqualTo("작성자");
    }

    @Test
    void 검색은_대소문자를_구분하지_않는다() {
        postService.create(EMAIL, new PostCreateRequest("FREE", "Spring Boot", "본문"));
        postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "SPRING 내용"));

        assertThat(postService.findAll(null, null, "sPrInG", null, PostSort.LATEST, 0, 10).content()).hasSize(2);
    }

    @Test
    void 검색_결과도_페이지로_나뉜다() {
        for (int i = 1; i <= 12; i++) {
            postService.create(EMAIL, new PostCreateRequest("FREE", "스프링" + i, "본문"));
        }
        postService.create(EMAIL, new PostCreateRequest("FREE", "다른 글", "본문"));

        PageResponse<PostSummaryResponse> first = postService.findAll(null, null, "스프링", null, PostSort.LATEST, 0, 10);
        PageResponse<PostSummaryResponse> second = postService.findAll(null, null, "스프링", null, PostSort.LATEST, 1, 10);

        assertThat(first.content()).hasSize(10);
        assertThat(first.totalElements()).isEqualTo(12);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(second.content()).extracting(PostSummaryResponse::title).containsExactly("스프링2", "스프링1");
    }

    @Test
    void 키워드가_없거나_공백이면_전체_목록을_반환한다() {
        postService.create(EMAIL, new PostCreateRequest("FREE", "첫째", "본문"));
        postService.create(EMAIL, new PostCreateRequest("FREE", "둘째", "본문"));

        assertThat(postService.findAll(null, null, null, null, PostSort.LATEST, 0, 10).totalElements()).isEqualTo(2);
        assertThat(postService.findAll(null, null, "", null, PostSort.LATEST, 0, 10).totalElements()).isEqualTo(2);
        assertThat(postService.findAll(null, null, "   ", null, PostSort.LATEST, 0, 10).totalElements()).isEqualTo(2);
    }

    @Test
    void 일치하는_글이_없으면_빈_페이지를_반환한다() {
        postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        PageResponse<PostSummaryResponse> result = postService.findAll(null, null, "없는키워드", null, PostSort.LATEST, 0, 10);

        assertThat(result.content()).isEmpty();
        assertThat(result.totalElements()).isZero();
    }

    @Test
    void 와일드카드_문자는_검색어_그대로_취급한다() {
        postService.create(EMAIL, new PostCreateRequest("FREE", "100% 보장", "본문"));
        postService.create(EMAIL, new PostCreateRequest("FREE", "a_b 규칙", "본문"));
        postService.create(EMAIL, new PostCreateRequest("FREE", "100 보장", "본문"));
        postService.create(EMAIL, new PostCreateRequest("FREE", "axb 규칙", "본문"));

        assertThat(postService.findAll(null, null, "100%", null, PostSort.LATEST, 0, 10).content()).extracting(PostSummaryResponse::title)
                .containsExactly("100% 보장");
        assertThat(postService.findAll(null, null, "a_b", null, PostSort.LATEST, 0, 10).content()).extracting(PostSummaryResponse::title)
                .containsExactly("a_b 규칙");
        assertThat(postService.findAll(null, null, "%", null, PostSort.LATEST, 0, 10).totalElements()).isEqualTo(1);
    }

    @Test
    void 긴_본문의_뒷부분에_있는_키워드도_검색된다() {
        String content = "가".repeat(2400) + " 스프링 " + "나".repeat(2400); // 5000자 제한 안, 255자보다 훨씬 뒤
        postService.create(EMAIL, new PostCreateRequest("FREE", "제목", content));

        assertThat(postService.findAll(null, null, "스프링", null, PostSort.LATEST, 0, 10).totalElements()).isEqualTo(1);
    }

    @Test
    void 이스케이프_문자_느낌표도_검색어_그대로_취급한다() {
        postService.create(EMAIL, new PostCreateRequest("FREE", "wow! 대박", "본문"));
        postService.create(EMAIL, new PostCreateRequest("FREE", "wow 대박", "본문"));
        postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문에 a!% 기호"));

        assertThat(postService.findAll(null, null, "wow!", null, PostSort.LATEST, 0, 10).content()).extracting(PostSummaryResponse::title)
                .containsExactly("wow! 대박");
        assertThat(postService.findAll(null, null, "a!%", null, PostSort.LATEST, 0, 10).content()).extracting(PostSummaryResponse::title)
                .containsExactly("제목");
    }

    @Test
    void 수정하면_제목과_본문이_바뀌고_수정시각이_갱신된다() throws InterruptedException {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));
        Thread.sleep(10); // 수정시각이 작성시각과 구분되도록

        PostResponse updated = postService.update(EMAIL, created.id(), new PostUpdateRequest(null, "새 제목", "새 본문"));

        assertThat(updated.title()).isEqualTo("새 제목");
        assertThat(updated.content()).isEqualTo("새 본문");
        assertThat(updated.author()).isEqualTo("작성자");
        assertThat(updated.updatedAt()).isAfter(created.updatedAt());
    }

    @Test
    void 없는_글을_수정하면_POST_NOT_FOUND_예외가_난다() {
        assertThatThrownBy(() -> postService.update(EMAIL, 999L, new PostUpdateRequest(null, "제목", "본문")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
    }

    @Test
    void 남의_글을_수정하면_FORBIDDEN_예외가_나고_내용은_그대로다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        assertThatThrownBy(() -> postService.update(OTHER_EMAIL, created.id(), new PostUpdateRequest(null, "해킹", "해킹")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(postService.findById(created.id(), null, "127.0.0.1").title()).isEqualTo("제목");
    }

    @Test
    void 제목이나_본문을_고치면_바뀌기_전_내용이_이력에_최신_수정순으로_남는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목1", "본문1"));

        postService.update(EMAIL, created.id(), new PostUpdateRequest(null, "제목2", "본문1"));
        postService.update(EMAIL, created.id(), new PostUpdateRequest(null, "제목2", "본문2"));
        postService.update(EMAIL, created.id(), new PostUpdateRequest(null, "제목3", "본문3"));

        PageResponse<PostRevisionResponse> revisions = postService.findRevisions(EMAIL, created.id(), 0, 10);
        assertThat(revisions.content()).extracting(PostRevisionResponse::title, PostRevisionResponse::content)
                .containsExactly(tuple("제목2", "본문2"), tuple("제목2", "본문1"), tuple("제목1", "본문1"));
        assertThat(revisions.content()).allSatisfy(r -> assertThat(r.editedAt()).isNotNull());
        assertThat(revisions.totalElements()).isEqualTo(3);
        // 지금 내용은 이력에 넣지 않는다
        assertThat(postService.findById(created.id(), null, "127.0.0.1").title()).isEqualTo("제목3");
    }

    @Test
    void 같은_값으로_고치거나_게시판만_옮기면_이력이_남지_않는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        postService.update(EMAIL, created.id(), new PostUpdateRequest(null, "제목", "본문"));
        PostResponse moved = postService.update(EMAIL, created.id(), new PostUpdateRequest("QNA", "제목", "본문"));

        assertThat(moved.board().code()).isEqualTo("QNA");
        assertThat(postRevisionRepository.count()).isZero();
    }

    @Test
    void 관리자는_남의_글_이력을_보고_다른_회원은_FORBIDDEN_없는_글은_POST_NOT_FOUND다() {
        Member admin = verified(new Member("admin@test.com", "encoded", "관리자"));
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));
        postService.update(EMAIL, created.id(), new PostUpdateRequest(null, "새 제목", "본문"));

        assertThat(postService.findRevisions("admin@test.com", created.id(), 0, 10).content())
                .extracting(PostRevisionResponse::title).containsExactly("제목");
        assertThatThrownBy(() -> postService.findRevisions(OTHER_EMAIL, created.id(), 0, 10))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> postService.findRevisions(EMAIL, 999L, 0, 10))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
    }

    @Test
    void 남의_글을_고치려다_FORBIDDEN이면_이력이_남지_않는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        assertThatThrownBy(() -> postService.update(OTHER_EMAIL, created.id(), new PostUpdateRequest(null, "해킹", "해킹")))
                .isInstanceOf(BusinessException.class);

        assertThat(postRevisionRepository.count()).isZero();
    }

    @Test
    void 글을_지우면_이력도_지워진다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));
        postService.update(EMAIL, created.id(), new PostUpdateRequest(null, "새 제목", "본문"));
        postRepository.flush();

        postService.delete(EMAIL, created.id());
        postRepository.flush();

        assertThat(postRevisionRepository.count()).isZero();
    }

    @Test
    void 없는_회원이_남의_글을_삭제하면_UNAUTHORIZED_예외가_나고_글은_남는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        assertThatThrownBy(() -> postService.delete("none@test.com", created.id()))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(postRepository.existsById(created.id())).isTrue();
    }

    @Test
    void 남의_글을_삭제하면_FORBIDDEN_예외가_나고_글은_남는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        assertThatThrownBy(() -> postService.delete(OTHER_EMAIL, created.id()))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(postRepository.existsById(created.id())).isTrue();
    }

    @Test
    void 관리자는_남의_글을_삭제할_수_있지만_수정은_FORBIDDEN이다() {
        Member admin = verified(new Member("admin@test.com", "encoded", "관리자"));
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        assertThatThrownBy(() -> postService.update("admin@test.com", created.id(), new PostUpdateRequest(null, "바꿈", "바꿈")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(postService.findById(created.id(), null, "127.0.0.1").title()).isEqualTo("제목");

        postService.delete("admin@test.com", created.id());

        assertThat(postRepository.existsById(created.id())).isFalse();
    }

    @Test
    void 삭제하면_조회되지_않는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        postService.delete(EMAIL, created.id());

        assertThatThrownBy(() -> postService.findById(created.id(), null, "127.0.0.1"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 게시글을_삭제하면_댓글도_삭제된다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));
        Post post = postRepository.findById(created.id()).orElseThrow();
        commentRepository.save(new Comment(post, "댓글1", writer));
        commentRepository.save(new Comment(post, "댓글2", writer));
        PostResponse other = postService.create(EMAIL, new PostCreateRequest("FREE", "다른 글", "본문"));
        commentRepository.save(new Comment(postRepository.findById(other.id()).orElseThrow(), "남는 댓글", writer));

        postService.delete(EMAIL, created.id());
        postRepository.flush();

        assertThat(commentRepository.findAll()).extracting(Comment::getContent).containsExactly("남는 댓글");
        assertThat(postRepository.existsById(created.id())).isFalse();
    }

    @Test
    void 없는_글은_POST_NOT_FOUND_예외가_난다() {
        assertThatThrownBy(() -> postService.findById(999L, null, "127.0.0.1"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
    }

    @Test
    void 내_글_목록은_내_글만_최신순으로_페이지를_나눈다() {
        for (int i = 1; i <= 12; i++) {
            postService.create(EMAIL, new PostCreateRequest("FREE", "내글" + i, "본문"));
            postService.create(OTHER_EMAIL, new PostCreateRequest("FREE", "남의글" + i, "본문"));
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
        postService.create(OTHER_EMAIL, new PostCreateRequest("FREE", "남의글", "본문"));

        PageResponse<PostSummaryResponse> result = postService.findMine(EMAIL, 0, 10);

        assertThat(result.content()).isEmpty();
        assertThat(result.totalElements()).isZero();
    }

    @Autowired
    PostLikeRepository postLikeRepository;

    @Autowired
    EntityManager entityManager;

    @Test
    void 좋아요하면_likeCount에_반영되고_취소하면_줄어든다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));
        assertThat(created.likeCount()).isZero();

        postService.like(OTHER_EMAIL, created.id());
        assertThat(postService.findById(created.id(), null, "127.0.0.1").likeCount()).isEqualTo(1);

        postService.unlike(OTHER_EMAIL, created.id());
        assertThat(postService.findById(created.id(), null, "127.0.0.1").likeCount()).isZero();
    }

    @Test
    void 같은_회원이_같은_글에_두_번_좋아요해도_한_번만_센다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        postService.like(OTHER_EMAIL, created.id());
        postService.like(OTHER_EMAIL, created.id());

        assertThat(postService.findById(created.id(), null, "127.0.0.1").likeCount()).isEqualTo(1);
    }

    @Test
    void 좋아요하지_않은_글을_취소해도_오류가_없고_다른_회원의_좋아요는_남는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));
        postService.like(EMAIL, created.id());

        postService.unlike(OTHER_EMAIL, created.id());

        assertThat(postService.findById(created.id(), null, "127.0.0.1").likeCount()).isEqualTo(1);
    }

    @Test
    void 여러_회원의_좋아요는_모두_세고_자기_글에도_할_수_있다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        postService.like(EMAIL, created.id());
        postService.like(OTHER_EMAIL, created.id());

        assertThat(postService.findById(created.id(), null, "127.0.0.1").likeCount()).isEqualTo(2);
    }

    @Test
    void 목록과_내_글_목록과_수정_응답에도_글별_likeCount가_담긴다() {
        PostResponse liked = postService.create(EMAIL, new PostCreateRequest("FREE", "좋아요 받은 글", "본문"));
        postService.create(EMAIL, new PostCreateRequest("FREE", "그냥 글", "본문"));
        postService.like(EMAIL, liked.id());
        postService.like(OTHER_EMAIL, liked.id());
        entityManager.clear(); // 좋아요 수는 일괄 갱신이라, 이 테스트의 한 트랜잭션에 남은 캐시를 비워야 새 값을 읽는다

        assertThat(postService.findAll(null, null, null, null, PostSort.LATEST, 0, 10).content())
                .extracting(PostSummaryResponse::title, PostSummaryResponse::likeCount)
                .containsExactly(tuple("그냥 글", 0L), tuple("좋아요 받은 글", 2L));
        assertThat(postService.findAll(null, null, "좋아요", null, PostSort.LATEST, 0, 10).content())
                .extracting(PostSummaryResponse::likeCount).containsExactly(2L);
        assertThat(postService.findMine(EMAIL, 0, 10).content())
                .extracting(PostSummaryResponse::likeCount).containsExactly(0L, 2L);
        assertThat(postService.update(EMAIL, liked.id(), new PostUpdateRequest(null, "수정", "본문")).likeCount())
                .isEqualTo(2);
    }

    @Test
    void 좋아요하지_않은_글을_취소해도_likeCount가_줄지_않는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        postService.unlike(OTHER_EMAIL, created.id());
        postService.unlike(OTHER_EMAIL, created.id());

        assertThat(postService.findById(created.id(), null, "127.0.0.1").likeCount()).isZero();
    }

    @Test
    void 상세_조회하면_조회수가_1_오르고_응답에_오른_값이_담긴다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));
        assertThat(created.viewCount()).isZero();

        assertThat(postService.findById(created.id(), null, "10.0.0.1").viewCount()).isEqualTo(1);
        assertThat(postService.findById(created.id(), null, "10.0.0.2").viewCount()).isEqualTo(2);
        assertThat(postService.findAll(null, null, null, null, PostSort.LATEST, 0, 10).content())
                .extracting(PostSummaryResponse::viewCount).containsExactly(2L);
    }

    @Test
    void 같은_사람이_기간_안에_다시_보면_조회수가_그대로이고_응답에_현재_값이_담긴다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        assertThat(postService.findById(created.id(), OTHER_EMAIL, "10.0.0.1").viewCount()).isEqualTo(1);
        assertThat(postService.findById(created.id(), OTHER_EMAIL, "10.0.0.9").viewCount()).isEqualTo(1); // 회원은 IP를 보지 않는다
        assertThat(postService.findById(created.id(), null, "10.0.0.1").viewCount()).isEqualTo(2); // 같은 IP라도 비로그인은 따로
        assertThat(postService.findById(created.id(), null, "10.0.0.1").viewCount()).isEqualTo(2);
    }

    @Test
    void 작성자_본인의_조회는_세지_않는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        PostResponse viewed = postService.findById(created.id(), EMAIL, "10.0.0.1");

        assertThat(viewed.viewCount()).isZero();
        assertThat(viewed.title()).isEqualTo("제목");
        assertThat(postService.findById(created.id(), OTHER_EMAIL, "10.0.0.1").viewCount()).isEqualTo(1);
    }

    @Test
    void 조회해도_updatedAt은_바뀌지_않는다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));
        postRepository.flush();
        entityManager.clear();
        var storedBefore = postRepository.findById(created.id()).orElseThrow().getUpdatedAt(); // DB에 저장된 값 기준으로 비교한다(메모리 시각은 DB보다 정밀하다)
        entityManager.clear();

        PostResponse viewed = postService.findById(created.id(), null, "127.0.0.1");

        assertThat(viewed.updatedAt()).isEqualTo(storedBefore);
    }

    @Test
    void 목록은_최신순_좋아요순_조회수순으로_정렬하고_값이_같으면_최신_글이_먼저다() {
        PostResponse first = postService.create(EMAIL, new PostCreateRequest("FREE", "첫째", "본문"));
        PostResponse second = postService.create(EMAIL, new PostCreateRequest("FREE", "둘째", "본문"));
        PostResponse third = postService.create(EMAIL, new PostCreateRequest("FREE", "셋째", "본문"));
        postService.like(EMAIL, first.id());
        postService.like(OTHER_EMAIL, first.id());
        postService.like(EMAIL, second.id());
        postService.findById(second.id(), null, "10.0.0.1");
        postService.findById(second.id(), null, "10.0.0.2");
        postService.findById(first.id(), null, "10.0.0.1");
        entityManager.clear();

        assertThat(titles(postService.findAll(null, null, null, null, PostSort.LATEST, 0, 10))).containsExactly("셋째", "둘째", "첫째");
        assertThat(titles(postService.findAll(null, null, null, null, PostSort.LIKES, 0, 10))).containsExactly("첫째", "둘째", "셋째");
        assertThat(titles(postService.findAll(null, null, null, null, PostSort.VIEWS, 0, 10))).containsExactly("둘째", "첫째", "셋째");

        // 좋아요 수가 같으면 최신 글 먼저
        postService.like(OTHER_EMAIL, second.id());
        entityManager.clear();
        assertThat(titles(postService.findAll(null, null, null, null, PostSort.LIKES, 0, 10))).containsExactly("둘째", "첫째", "셋째");
        postService.like(EMAIL, third.id());
        postService.like(OTHER_EMAIL, third.id());
        entityManager.clear();
        assertThat(titles(postService.findAll(null, null, null, null, PostSort.LIKES, 0, 10))).containsExactly("셋째", "둘째", "첫째");
    }

    @Test
    void 검색과_정렬을_함께_쓸_수_있고_페이지를_나눠도_정렬이_유지된다() {
        PostResponse a = postService.create(EMAIL, new PostCreateRequest("FREE", "스프링 A", "본문"));
        PostResponse b = postService.create(EMAIL, new PostCreateRequest("FREE", "스프링 B", "본문"));
        postService.create(EMAIL, new PostCreateRequest("FREE", "다른 글", "본문"));
        postService.like(EMAIL, a.id());
        postService.like(OTHER_EMAIL, a.id());
        postService.like(EMAIL, b.id());
        entityManager.clear();

        PageResponse<PostSummaryResponse> firstPage = postService.findAll(null, null, "스프링", null, PostSort.LIKES, 0, 1);
        PageResponse<PostSummaryResponse> secondPage = postService.findAll(null, null, "스프링", null, PostSort.LIKES, 1, 1);

        assertThat(firstPage.totalElements()).isEqualTo(2);
        assertThat(titles(firstPage)).containsExactly("스프링 A");
        assertThat(titles(secondPage)).containsExactly("스프링 B");
    }

    @Test
    void 모르는_sort_값은_INVALID_SORT_예외가_난다() {
        assertThat(PostSort.from("likes")).isEqualTo(PostSort.LIKES);
        assertThatThrownBy(() -> PostSort.from("popular"))
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.INVALID_SORT);
        assertThatThrownBy(() -> PostSort.from("LIKES"))
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.INVALID_SORT);
    }

    private static List<String> titles(PageResponse<PostSummaryResponse> page) {
        return page.content().stream().map(PostSummaryResponse::title).toList();
    }

    @Test
    void 게시글을_삭제하면_좋아요도_삭제된다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));
        PostResponse other = postService.create(EMAIL, new PostCreateRequest("FREE", "다른 글", "본문"));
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
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));

        assertThatThrownBy(() -> postService.like("none@test.com", created.id()))
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThatThrownBy(() -> postService.unlike("none@test.com", created.id()))
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED);
    }
}
