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
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** 글 목록의 내가 스크랩한 표시(docs/50). 좋아요(docs/46)와 한 쿼리로 읽는다. */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, PostService.class, BookmarkService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class PostListBookmarkedServiceTest {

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

    private Long post(String title) {
        Long id = postRepository.save(new Post(title, "본문", writer, boardRepository.findByCode("FREE").orElseThrow()))
                .getId();
        postService.pin(ADMIN, id); // 고정 공지 목록에도 나오도록
        postService.like(OTHER, id); // 인기 글은 좋아요가 있는 글만 나온다. 남의 좋아요라 READER의 liked와 무관
        return id;
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    /** READER가 보는 각 글 목록. 내 글 목록은 WRITER 본인이 본다. */
    private List<Supplier<List<PostSummaryResponse>>> lists(String viewer) {
        return List.of(
                () -> postService.findAll(viewer, null, null, null, PostSort.LATEST, 0, 10).content(),
                () -> postService.findAll(viewer, "FREE", null, null, PostSort.LATEST, 0, 10).content(),
                () -> postService.findAll(viewer, null, "글", null, PostSort.LATEST, 0, 10).content(),
                () -> postService.findAll(viewer, "FREE", "글", null, PostSort.LATEST, 0, 10).content(),
                () -> postService.findPopular(viewer, null, PostPeriod.WEEK, 10),
                () -> postService.findPopular(viewer, "FREE", PostPeriod.WEEK, 10),
                () -> postService.findByMember(viewer, writer.getId(), 0, 10).posts().content(),
                () -> postService.findNotices(viewer, 10));
    }

    private static List<Long> bookmarked(List<PostSummaryResponse> posts) {
        return posts.stream().filter(PostSummaryResponse::bookmarked).map(PostSummaryResponse::id).toList();
    }

    private static List<Long> liked(List<PostSummaryResponse> posts) {
        return posts.stream().filter(PostSummaryResponse::liked).map(PostSummaryResponse::id).toList();
    }

    @Test
    void 내가_스크랩한_글만_모든_글_목록에서_bookmarked가_true이고_liked와_따로_정해진다() {
        Long both = post("둘 다 한 글");
        Long bookmarkedOnly = post("스크랩만 한 글");
        Long likedOnly = post("좋아요만 한 글");
        Long othersBookmark = post("남이 스크랩한 글");
        bookmarkService.bookmark(READER, both);
        postService.like(READER, both);
        bookmarkService.bookmark(READER, bookmarkedOnly);
        postService.like(READER, likedOnly);
        bookmarkService.bookmark(OTHER, othersBookmark);
        flushAndClear();

        for (Supplier<List<PostSummaryResponse>> list : lists(READER)) {
            List<PostSummaryResponse> posts = list.get();
            assertThat(posts).hasSize(4);
            assertThat(bookmarked(posts)).containsExactlyInAnyOrder(both, bookmarkedOnly);
            assertThat(liked(posts)).containsExactlyInAnyOrder(both, likedOnly);
        }
    }

    @Test
    void 내_글_목록은_내가_스크랩한_내_글만_true이고_숨긴_글도_실제_값이다() {
        Long bookmarked = post("스크랩한 글");
        Long hidden = post("숨긴 글");
        post("그냥 글");
        bookmarkService.bookmark(WRITER, bookmarked);
        bookmarkService.bookmark(WRITER, hidden);
        postRepository.hide(hidden, LocalDateTime.now());
        flushAndClear();

        List<PostSummaryResponse> mine = postService.findMine(WRITER, 0, 10).content();

        assertThat(bookmarked(mine)).containsExactlyInAnyOrder(bookmarked, hidden);
        assertThat(mine).filteredOn(PostSummaryResponse::hidden).extracting(PostSummaryResponse::id)
                .containsExactly(hidden);
    }

    @Test
    void 로그인하지_않은_요청은_모두_false다() {
        Long id = post("스크랩한 글");
        bookmarkService.bookmark(READER, id);
        flushAndClear();

        for (Supplier<List<PostSummaryResponse>> list : lists(null)) {
            assertThat(list.get()).hasSize(1).noneMatch(PostSummaryResponse::bookmarked);
        }
    }

    @Test
    void 로그인한_회원의_목록_조회도_쿼리_수가_글_수와_상관없이_일정하다() {
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        List<Supplier<List<PostSummaryResponse>>> lists = new ArrayList<>(lists(READER));
        lists.add(() -> postService.findMine(WRITER, 0, 10).content());
        addBookmarkedPost();
        long[] few = lists.stream().mapToLong(list -> queryCount(statistics, list)).toArray();

        for (int i = 0; i < 8; i++) {
            addBookmarkedPost();
        }
        long[] many = lists.stream().mapToLong(list -> queryCount(statistics, list)).toArray();

        assertThat(many).containsExactly(few);
    }

    private void addBookmarkedPost() {
        Long id = post("글");
        bookmarkService.bookmark(READER, id);
        bookmarkService.bookmark(WRITER, id);
    }

    private long queryCount(Statistics statistics, Supplier<List<PostSummaryResponse>> list) {
        flushAndClear();
        statistics.clear();
        List<PostSummaryResponse> posts = list.get();
        assertThat(posts).isNotEmpty().allMatch(PostSummaryResponse::bookmarked);
        return statistics.getPrepareStatementCount();
    }
}
