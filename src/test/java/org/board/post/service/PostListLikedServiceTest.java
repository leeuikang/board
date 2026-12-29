package org.board.post.service;

import jakarta.persistence.EntityManager;
import org.board.attachment.service.AttachmentService;
import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.board.repository.BoardRepository;
import org.board.global.config.JpaAuditingConfig;
import org.board.member.domain.Member;
import org.board.member.domain.Role;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.notification.service.MentionNotifier;
import org.board.poll.service.PollService;
import org.board.post.domain.Post;
import org.board.post.domain.PostPeriod;
import org.board.post.domain.PostSort;
import org.board.post.dto.BookmarkedPostResponse;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.repository.PostRepository;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** 글 목록의 내가 누른 좋아요 표시(docs/46). */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, PostService.class, BookmarkService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class PostListLikedServiceTest {

    static final String READER = "reader@test.com";
    static final String OTHER = "other@test.com";
    static final String WRITER = "writer@test.com";
    static final String ADMIN = "admin@test.com";

    @Autowired
    PostService postService;
    @Autowired
    BookmarkService bookmarkService;
    @Autowired
    PostRepository postRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    EntityManager entityManager;

    Member writer;

    @BeforeEach
    void setUp() {
        memberRepository.save(new Member(READER, "encoded", "독자"));
        memberRepository.save(new Member(OTHER, "encoded", "다른사람"));
        writer = memberRepository.save(new Member(WRITER, "encoded", "작성자"));
        Member admin = new Member(ADMIN, "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
    }

    private Long post(String boardCode, String title) {
        return postRepository.save(new Post(title, "본문", writer, boardRepository.findByCode(boardCode).orElseThrow()))
                .getId();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    /** 목록에서 liked가 true인 글의 id. */
    private static List<Long> liked(List<PostSummaryResponse> posts) {
        return posts.stream().filter(PostSummaryResponse::liked).map(PostSummaryResponse::id).toList();
    }

    @Test
    void 내가_좋아요를_누른_글만_목록_검색_인기_글_회원_글_목록에서_liked가_true다() {
        Long liked = post("FREE", "좋아요한 글");
        Long othersLike = post("FREE", "남이 좋아요한 글");
        Long plain = post("FREE", "그냥 글");
        postService.like(READER, liked);
        postService.like(OTHER, othersLike);
        flushAndClear();

        assertThat(liked(postService.findAll(READER, null, null, null, PostSort.LATEST, 0, 10).content()))
                .containsExactly(liked);
        assertThat(liked(postService.findAll(READER, "FREE", null, null, PostSort.LATEST, 0, 10).content()))
                .containsExactly(liked);
        assertThat(liked(postService.findAll(READER, null, "글", null, PostSort.LATEST, 0, 10).content()))
                .containsExactly(liked);
        assertThat(liked(postService.findAll(READER, "FREE", "글", null, PostSort.LATEST, 0, 10).content()))
                .containsExactly(liked);
        assertThat(liked(postService.findPopular(READER, null, PostPeriod.WEEK, 10))).containsExactly(liked);
        assertThat(liked(postService.findPopular(READER, "FREE", PostPeriod.WEEK, 10))).containsExactly(liked);
        assertThat(liked(postService.findByMember(READER, writer.getId(), 0, 10).posts().content()))
                .containsExactly(liked);
        assertThat(postService.findAll(READER, null, null, null, PostSort.LATEST, 0, 10).content())
                .extracting(PostSummaryResponse::id).contains(plain);
    }

    @Test
    void 내_글_목록은_내가_좋아요를_누른_내_글만_true이고_숨긴_글도_실제_값이다() {
        Long liked = post("FREE", "좋아요한 글");
        Long hidden = post("FREE", "숨긴 글");
        post("FREE", "그냥 글");
        postService.like(WRITER, liked);
        postService.like(WRITER, hidden);
        postRepository.hide(hidden, LocalDateTime.now());
        flushAndClear();

        List<PostSummaryResponse> mine = postService.findMine(WRITER, 0, 10).content();

        assertThat(liked(mine)).containsExactlyInAnyOrder(liked, hidden);
        assertThat(mine).filteredOn(PostSummaryResponse::hidden).extracting(PostSummaryResponse::id)
                .containsExactly(hidden);
    }

    @Test
    void 고정_공지도_내가_좋아요를_누른_글만_true다() {
        Long liked = post("NOTICE", "좋아요한 공지");
        Long plain = post("FREE", "그냥 공지");
        postService.pin(ADMIN, liked);
        postService.pin(ADMIN, plain);
        postService.like(READER, liked);
        flushAndClear();

        List<PostSummaryResponse> notices = postService.findNotices(READER, 10);

        assertThat(notices).hasSize(2);
        assertThat(liked(notices)).containsExactly(liked);
    }

    @Test
    void 내_스크랩_목록도_내가_좋아요를_누른_글만_true다() {
        Long liked = post("FREE", "좋아요한 글");
        Long plain = post("FREE", "그냥 글");
        bookmarkService.bookmark(READER, liked);
        bookmarkService.bookmark(READER, plain);
        postService.like(READER, liked);
        postService.like(OTHER, plain);
        flushAndClear();

        List<BookmarkedPostResponse> rows = bookmarkService.findMine(READER, 0, 10).content();

        assertThat(rows).hasSize(2);
        assertThat(rows).filteredOn(BookmarkedPostResponse::liked).extracting(BookmarkedPostResponse::id)
                .containsExactly(liked);
    }

    @Test
    void 로그인하지_않은_요청은_모두_false다() {
        Long id = post("FREE", "좋아요한 글");
        postService.pin(ADMIN, id);
        postService.like(READER, id);
        flushAndClear();

        assertThat(postService.findAll(null, null, null, null, PostSort.LATEST, 0, 10).content())
                .hasSize(1).noneMatch(PostSummaryResponse::liked);
        assertThat(postService.findAll(null, "FREE", "글", null, PostSort.LATEST, 0, 10).content())
                .hasSize(1).noneMatch(PostSummaryResponse::liked);
        assertThat(postService.findPopular(null, null, PostPeriod.WEEK, 10)).hasSize(1).noneMatch(PostSummaryResponse::liked);
        assertThat(postService.findByMember(null, writer.getId(), 0, 10).posts().content())
                .hasSize(1).noneMatch(PostSummaryResponse::liked);
        assertThat(postService.findNotices(null, 10)).hasSize(1).noneMatch(PostSummaryResponse::liked);
    }

    @Test
    void 로그인한_회원의_목록_조회도_쿼리_수가_글_수와_상관없이_일정하다() {
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        // 각 목록의 liked 값(PostService의 목록과 내 스크랩 목록)
        List<Supplier<List<Boolean>>> lists = List.of(
                () -> likedFlags(postService.findAll(READER, null, null, null, PostSort.LATEST, 0, 10).content()),
                () -> likedFlags(postService.findAll(READER, "FREE", "글", null, PostSort.LATEST, 0, 10).content()),
                () -> likedFlags(postService.findPopular(READER, null, PostPeriod.WEEK, 10)),
                () -> likedFlags(postService.findPopular(READER, "FREE", PostPeriod.WEEK, 10)),
                () -> likedFlags(postService.findByMember(READER, writer.getId(), 0, 10).posts().content()),
                () -> likedFlags(postService.findMine(WRITER, 0, 10).content()),
                () -> likedFlags(postService.findNotices(READER, 10)),
                () -> bookmarkService.findMine(READER, 0, 10).content().stream().map(BookmarkedPostResponse::liked).toList());
        addLikedPinnedPost();
        long[] few = lists.stream().mapToLong(list -> queryCount(statistics, list)).toArray();

        for (int i = 0; i < 8; i++) {
            addLikedPinnedPost();
        }
        long[] many = lists.stream().mapToLong(list -> queryCount(statistics, list)).toArray();

        assertThat(many).containsExactly(few);
    }

    private void addLikedPinnedPost() {
        Long id = post("FREE", "글");
        postService.pin(ADMIN, id);
        postService.like(READER, id);
        postService.like(WRITER, id);
        bookmarkService.bookmark(READER, id);
    }

    private static List<Boolean> likedFlags(List<PostSummaryResponse> posts) {
        return posts.stream().map(PostSummaryResponse::liked).toList();
    }

    private long queryCount(Statistics statistics, Supplier<List<Boolean>> list) {
        flushAndClear();
        statistics.clear();
        List<Boolean> liked = list.get();
        assertThat(liked).isNotEmpty().containsOnly(true);
        return statistics.getPrepareStatementCount();
    }
}
