package org.board.post.service;

import jakarta.persistence.EntityManager;
import org.board.attachment.service.AttachmentService;
import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.notification.service.MentionNotifier;
import org.board.board.domain.Board;
import org.board.board.repository.BoardRepository;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.global.exception.RateLimitException;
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
import org.board.post.dto.PostSummaryResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.repository.PostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.board.member.MemberFixtures.verified;

/** 게시판별 글 작성·목록·검색·정렬·이동(docs/23). */
@DataJpaTest(properties = "board.write-limit.post=3") // 테스트 설정은 한도를 크게 둔다. 한도 순서 확인용으로 실제 값
@Import({AdminAuditLogService.class, PostService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class PostBoardServiceTest {

    static final String ADMIN = "admin@test.com";
    static final String USER = "user@test.com";

    @Autowired
    PostService postService;
    @Autowired
    PostRepository postRepository;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    EntityManager entityManager;

    Member admin;
    Member user;

    @BeforeEach
    void setUp() {
        admin = verified(new Member(ADMIN, "encoded", "관리자"));
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        user = memberRepository.save(verified(new Member(USER, "encoded", "회원")));
    }

    private Board board(String code) {
        return boardRepository.findByCode(code).orElseThrow();
    }

    /** 작성 한도(회원당 1분 3개)를 피해 저장소로 바로 만든다. */
    private Long post(String code, String title) {
        return postRepository.save(new Post(title, "본문", user, board(code))).getId();
    }

    private List<String> titles(String boardCode, String keyword, PostSort sort) {
        entityManager.flush();
        entityManager.clear();
        return postService.findAll(null, boardCode, keyword, null, sort, 0, 10).content().stream()
                .map(PostSummaryResponse::title).toList();
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    @Test
    void 게시판에_글을_쓰면_응답과_목록에_게시판이_담긴다() {
        PostResponse created = postService.create(USER, new PostCreateRequest("QNA", "질문", "본문"));

        assertThat(created.board().code()).isEqualTo("QNA");
        assertThat(created.board().name()).isEqualTo("질문");
        PageResponse<PostSummaryResponse> list = postService.findAll(null, "QNA", null, null, PostSort.LATEST, 0, 10);
        assertThat(list.content()).singleElement().satisfies(p -> assertThat(p.board().code()).isEqualTo("QNA"));
    }

    @Test
    void 게시판별로_목록_검색_정렬을_한다() {
        post("FREE", "자유 스프링");
        Long popular = post("QNA", "질문 스프링");
        post("QNA", "질문 자바");
        postRepository.addLikeCount(popular, 5);
        postRepository.incrementViewCount(popular);
        postRepository.addCommentCount(popular, 2);

        assertThat(titles("QNA", null, PostSort.LATEST)).containsExactly("질문 자바", "질문 스프링");
        assertThat(titles("QNA", "스프링", PostSort.LATEST)).containsExactly("질문 스프링");
        assertThat(titles("FREE", "스프링", PostSort.LATEST)).containsExactly("자유 스프링");
        assertThat(titles("QNA", null, PostSort.LIKES)).containsExactly("질문 스프링", "질문 자바");
        assertThat(titles("QNA", null, PostSort.VIEWS)).containsExactly("질문 스프링", "질문 자바");
        assertThat(titles("QNA", null, PostSort.COMMENTS)).containsExactly("질문 스프링", "질문 자바");
    }

    @Test
    void 빈_board는_board_없이_조회한_것과_같다() {
        post("FREE", "자유");
        postRepository.save(new Post("공지", "본문", admin, board("NOTICE")));

        assertThat(titles("", null, PostSort.LATEST)).containsExactly("자유");
        assertThat(titles(" ", null, PostSort.LATEST)).containsExactly("자유");
    }

    @Test
    void 작성_한도를_다_쓴_일반_회원이_공지에_쓰면_429가_아니라_403이다() {
        for (int i = 0; i < 3; i++) {
            postService.create(USER, new PostCreateRequest("FREE", "글" + i, "본문"));
        }

        assertThat(errorOf(() -> postService.create(USER, new PostCreateRequest("NOTICE", "공지", "본문"))))
                .isEqualTo(ErrorCode.ADMIN_ONLY_BOARD);
        assertThrows(RateLimitException.class,
                () -> postService.create(USER, new PostCreateRequest("FREE", "넷째", "본문")));
    }

    @Test
    void board_없이_조회하면_공지를_뺀_전체_글이_나온다() {
        post("FREE", "자유 스프링");
        post("QNA", "질문 스프링");
        postRepository.save(new Post("공지 스프링", "본문", admin, board("NOTICE")));

        assertThat(titles(null, null, PostSort.LATEST)).containsExactly("질문 스프링", "자유 스프링");
        assertThat(titles(null, "스프링", PostSort.LATEST)).containsExactly("질문 스프링", "자유 스프링");
        assertThat(titles("NOTICE", null, PostSort.LATEST)).containsExactly("공지 스프링");
    }

    @Test
    void 관리자_전용으로_바꾼_게시판도_전체_목록에서_빠진다() {
        post("QNA", "질문");
        board("QNA").update("질문", true);

        assertThat(titles(null, null, PostSort.LATEST)).isEmpty();
    }

    @Test
    void 모르는_게시판은_목록과_작성_모두_400이다() {
        assertThat(errorOf(() -> postService.findAll(null, "NONE", null, null, PostSort.LATEST, 0, 10)))
                .isEqualTo(ErrorCode.INVALID_BOARD);
        assertThat(errorOf(() -> postService.create(USER, new PostCreateRequest("NONE", "제목", "본문"))))
                .isEqualTo(ErrorCode.INVALID_BOARD);
        assertThat(postRepository.count()).isZero();
    }

    @Test
    void 공지_게시판에_일반_회원이_쓰면_403이고_관리자는_된다() {
        assertThat(errorOf(() -> postService.create(USER, new PostCreateRequest("NOTICE", "공지", "본문"))))
                .isEqualTo(ErrorCode.ADMIN_ONLY_BOARD);

        PostResponse notice = postService.create(ADMIN, new PostCreateRequest("NOTICE", "공지", "본문"));

        assertThat(notice.board().code()).isEqualTo("NOTICE");
    }

    @Test
    void 정지된_일반_회원은_공지에_써도_정지_403이고_모르는_게시판은_400이_먼저다() {
        user.suspend(Instant.now().plusSeconds(3600), "스팸", null);

        assertThat(errorOf(() -> postService.create(USER, new PostCreateRequest("NOTICE", "공지", "본문"))))
                .isEqualTo(ErrorCode.MEMBER_SUSPENDED);
        assertThat(errorOf(() -> postService.create(USER, new PostCreateRequest("NONE", "제목", "본문"))))
                .isEqualTo(ErrorCode.INVALID_BOARD);
    }

    @Test
    void 수정에서_board를_주면_옮기고_빼면_그대로다() {
        Long id = post("FREE", "글");

        PostResponse moved = postService.update(USER, id, new PostUpdateRequest("QNA", "글", "본문"));
        postService.update(USER, id, new PostUpdateRequest("", "수정", "본문")); // 빈 값도 옮기지 않는다
        PostResponse kept = postService.update(USER, id, new PostUpdateRequest(null, "수정", "본문"));

        assertThat(moved.board().code()).isEqualTo("QNA");
        assertThat(kept.board().code()).isEqualTo("QNA");
        assertThat(titles("QNA", null, PostSort.LATEST)).containsExactly("수정");
        assertThat(titles("FREE", null, PostSort.LATEST)).isEmpty();
    }

    @Test
    void 일반_회원은_공지로_옮길_수_없고_모르는_게시판은_400이며_글은_그대로다() {
        Long id = post("FREE", "글");

        assertThat(errorOf(() -> postService.update(USER, id, new PostUpdateRequest("NOTICE", "수정", "본문"))))
                .isEqualTo(ErrorCode.ADMIN_ONLY_BOARD);
        assertThat(errorOf(() -> postService.update(USER, id, new PostUpdateRequest("NONE", "수정", "본문"))))
                .isEqualTo(ErrorCode.INVALID_BOARD);
        entityManager.clear();
        Post post = postRepository.findById(id).orElseThrow();
        assertThat(post.getBoard().getCode()).isEqualTo("FREE");
        assertThat(post.getTitle()).isEqualTo("글");
    }

    @Test
    void 관리자는_자기_글을_공지로_옮길_수_있다() {
        Long id = postRepository.save(new Post("글", "본문", admin, board("FREE"))).getId();

        PostResponse moved = postService.update(ADMIN, id, new PostUpdateRequest("NOTICE", "글", "본문"));

        assertThat(moved.board().code()).isEqualTo("NOTICE");
    }

    @Test
    void 내_글_목록은_게시판과_무관하게_모두_나오고_게시판을_담는다() {
        postRepository.save(new Post("공지", "본문", admin, board("NOTICE")));
        postRepository.save(new Post("자유", "본문", admin, board("FREE")));
        entityManager.flush();
        entityManager.clear();

        assertThat(postService.findMine(ADMIN, 0, 10).content())
                .extracting(p -> p.board().code()).containsExactly("FREE", "NOTICE");
    }
}
