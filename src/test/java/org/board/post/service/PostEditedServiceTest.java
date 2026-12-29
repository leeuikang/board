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
import org.board.post.dto.PostUpdateRequest;
import org.board.post.repository.PostRepository;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** 글 목록들의 수정 여부 표시(docs/49). editedAt은 글 컬럼이라 목록 쿼리가 늘지 않는다. */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, PostService.class, BookmarkService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class PostEditedServiceTest {

    static final String READER = "reader@test.com";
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
        writer = memberRepository.save(new Member(WRITER, "encoded", "작성자"));
        Member admin = new Member(ADMIN, "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
    }

    private Long post(String title) {
        Long id = postRepository.save(new Post(title, "본문", writer, boardRepository.findByCode("FREE").orElseThrow()))
                .getId();
        postService.pin(ADMIN, id); // 고정 공지 목록에도 나오도록
        bookmarkService.bookmark(READER, id); // 내 스크랩 목록에도 나오도록
        postService.like(READER, id); // 인기 글은 좋아요가 있는 글만 나온다
        return id;
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    /** 각 글 목록(id → editedAt). 값이 null일 수 있어 맵으로 모은다. */
    private List<Supplier<Map<Long, LocalDateTime>>> lists() {
        return List.of(
                () -> editedAt(postService.findAll(READER, null, null, null, PostSort.LATEST, 0, 10).content()),
                () -> editedAt(postService.findAll(READER, "FREE", "글", null, PostSort.LATEST, 0, 10).content()),
                () -> editedAt(postService.findPopular(READER, null, PostPeriod.WEEK, 10)),
                () -> editedAt(postService.findPopular(READER, "FREE", PostPeriod.WEEK, 10)),
                () -> editedAt(postService.findByMember(READER, writer.getId(), 0, 10).posts().content()),
                () -> editedAt(postService.findMine(WRITER, 0, 10).content()),
                () -> editedAt(postService.findNotices(READER, 10)),
                () -> bookmarkService.findMine(READER, 0, 10).content().stream().collect(
                        HashMap::new, (map, row) -> map.put(row.id(), row.editedAt()), Map::putAll));
    }

    private static Map<Long, LocalDateTime> editedAt(List<PostSummaryResponse> posts) {
        return posts.stream().collect(
                HashMap::new, (map, post) -> map.put(post.id(), post.editedAt()), Map::putAll);
    }

    @Test
    void 글_목록들은_고친_글의_editedAt을_담고_고치지_않은_글은_null이다() {
        Long edited = post("고친 글");
        Long untouched = post("그냥 글");
        postService.update(WRITER, edited, new PostUpdateRequest(null, "고친 글 제목", "본문"));
        flushAndClear();
        LocalDateTime editedAt = postRepository.findById(edited).orElseThrow().getEditedAt();
        assertThat(editedAt).isNotNull();

        for (Supplier<Map<Long, LocalDateTime>> list : lists()) {
            Map<Long, LocalDateTime> rows = list.get();
            assertThat(rows).containsKeys(edited, untouched);
            assertThat(rows.get(edited)).isEqualTo(editedAt);
            assertThat(rows.get(untouched)).isNull();
        }
    }

    @Test
    void 글_목록들의_쿼리_수가_고친_글_수와_상관없이_일정하다() {
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        addEditedPost();
        long[] few = lists().stream().mapToLong(list -> queryCount(statistics, list)).toArray();

        for (int i = 0; i < 8; i++) {
            addEditedPost();
        }
        long[] many = lists().stream().mapToLong(list -> queryCount(statistics, list)).toArray();

        assertThat(many).containsExactly(few);
    }

    /** 속도 제한(글 수정 5회)을 피하려고 editedAt을 DB에서 바로 채운다. */
    private void addEditedPost() {
        Long id = post("글");
        entityManager.flush();
        entityManager.createNativeQuery("update post set edited_at = current_timestamp where id = :id")
                .setParameter("id", id).executeUpdate();
    }

    private long queryCount(Statistics statistics, Supplier<Map<Long, LocalDateTime>> list) {
        flushAndClear();
        statistics.clear();
        Map<Long, LocalDateTime> rows = list.get();
        assertThat(rows).isNotEmpty().doesNotContainValue(null);
        return statistics.getPrepareStatementCount();
    }
}
