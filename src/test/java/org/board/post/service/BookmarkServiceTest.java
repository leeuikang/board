package org.board.post.service;

import org.board.board.domain.Board;
import org.board.board.repository.BoardRepository;
import jakarta.persistence.EntityManager;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.post.domain.Post;
import org.board.post.dto.BookmarkedPostResponse;
import org.board.post.repository.BookmarkRepository;
import org.board.post.repository.PostRepository;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 스크랩(docs/18). */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({BookmarkService.class, JpaAuditingConfig.class})
class BookmarkServiceTest {

    @Autowired
    BoardRepository boardRepository;

    private Board free() {
        return boardRepository.findByCode("FREE").orElseThrow();
    }

    static final String EMAIL = "reader@test.com";
    static final String OTHER_EMAIL = "other@test.com";

    @Autowired
    BookmarkService bookmarkService;
    @Autowired
    BookmarkRepository bookmarkRepository;
    @Autowired
    PostRepository postRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    EntityManager entityManager;

    Member reader;
    Member writer;

    @BeforeEach
    void setUp() {
        reader = memberRepository.save(new Member(EMAIL, "encoded", "독자"));
        memberRepository.save(new Member(OTHER_EMAIL, "encoded", "다른사람"));
        writer = memberRepository.save(new Member("writer@test.com", "encoded", "작성자"));
    }

    private Long post(String title) {
        return postRepository.save(new Post(title, "본문", writer, free())).getId();
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    @Test
    void 스크랩하면_저장되고_두_번_해도_한_번만_저장된다() {
        Long postId = post("글");

        bookmarkService.bookmark(EMAIL, postId);
        bookmarkService.bookmark(EMAIL, postId);

        assertThat(bookmarkRepository.count()).isEqualTo(1);
    }

    @Test
    void 취소하면_지워지고_스크랩하지_않은_글을_취소해도_오류가_없다() {
        Long postId = post("글");
        bookmarkService.bookmark(EMAIL, postId);

        bookmarkService.unbookmark(EMAIL, postId);
        bookmarkService.unbookmark(EMAIL, postId);

        assertThat(bookmarkRepository.count()).isZero();
    }

    @Test
    void 없는_글은_404고_없는_회원은_401이다() {
        Long postId = post("글");

        assertThat(errorOf(() -> bookmarkService.bookmark(EMAIL, 999L))).isEqualTo(ErrorCode.POST_NOT_FOUND);
        assertThat(errorOf(() -> bookmarkService.unbookmark(EMAIL, 999L))).isEqualTo(ErrorCode.POST_NOT_FOUND);
        assertThat(errorOf(() -> bookmarkService.bookmark("none@test.com", postId))).isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(errorOf(() -> bookmarkService.findMine("none@test.com", 0, 10))).isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 자기_글도_스크랩할_수_있다() {
        Long own = postRepository.save(new Post("내 글", "본문", reader, free())).getId();

        bookmarkService.bookmark(EMAIL, own);

        assertThat(bookmarkService.findMine(EMAIL, 0, 10).content()).extracting(BookmarkedPostResponse::id)
                .containsExactly(own);
    }

    @Test
    void 내_스크랩_목록은_내_것만_스크랩한_최신순으로_페이지를_나누고_글_요약과_스크랩_시각을_담는다() {
        Long first = post("첫째");
        Long second = post("둘째");
        Long third = post("셋째");
        bookmarkService.bookmark(EMAIL, second);
        bookmarkService.bookmark(EMAIL, first); // 글은 오래됐지만 나중에 스크랩
        bookmarkService.bookmark(EMAIL, third);
        bookmarkService.bookmark(OTHER_EMAIL, first);
        entityManager.flush();
        entityManager.clear();

        PageResponse<BookmarkedPostResponse> page0 = bookmarkService.findMine(EMAIL, 0, 2);
        PageResponse<BookmarkedPostResponse> page1 = bookmarkService.findMine(EMAIL, 1, 2);

        assertThat(page0.content()).extracting(BookmarkedPostResponse::title).containsExactly("셋째", "첫째");
        assertThat(page1.content()).extracting(BookmarkedPostResponse::title).containsExactly("둘째");
        assertThat(page0.totalElements()).isEqualTo(3);
        assertThat(page0.totalPages()).isEqualTo(2);
        BookmarkedPostResponse row = page0.content().get(0);
        assertThat(row.author()).isEqualTo("작성자");
        assertThat(row.bookmarkedAt()).isNotNull().isAfterOrEqualTo(row.createdAt());
    }

    @Test
    void 글을_지우면_스크랩도_DB의_CASCADE로_함께_지워진다() {
        Long postId = post("글");
        bookmarkService.bookmark(EMAIL, postId);
        bookmarkService.bookmark(OTHER_EMAIL, postId);
        entityManager.flush();
        entityManager.clear();

        postRepository.deleteById(postId);
        entityManager.flush();

        assertThat(bookmarkRepository.count()).isZero();
        assertThat(bookmarkService.findMine(EMAIL, 0, 10).content()).isEmpty();
    }

    @Test
    void 내_스크랩_목록_조회의_쿼리_수는_스크랩_수와_상관없이_일정하다() {
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        bookmarkService.bookmark(EMAIL, post("하나"));
        long few = listQueryCount(statistics);

        for (int i = 0; i < 8; i++) {
            Member author = memberRepository.save(new Member("author" + i + "@test.com", "encoded", "작성자" + i));
            bookmarkService.bookmark(EMAIL, postRepository.save(new Post("글" + i, "본문", author, free())).getId());
        }
        long many = listQueryCount(statistics);

        assertThat(many).isEqualTo(few);
    }

    private long listQueryCount(Statistics statistics) {
        entityManager.flush();
        entityManager.clear();
        statistics.clear();
        PageResponse<BookmarkedPostResponse> page = bookmarkService.findMine(EMAIL, 0, 10);
        assertThat(page.content()).allMatch(row -> row.author() != null);
        return statistics.getPrepareStatementCount();
    }
}
