package org.board.post.service;

import jakarta.persistence.EntityManager;
import org.board.attachment.service.AttachmentService;
import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.notification.service.MentionNotifier;
import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.service.CommentService;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.dto.PageResponse;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.poll.service.PollService;
import org.board.post.domain.PostSort;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.dto.PostUpdateRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.board.member.MemberFixtures.verified;

/** 글의 댓글 수(docs/16). */
@DataJpaTest
@Import({AdminAuditLogService.class, PostService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, CommentService.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class CommentCountServiceTest {

    static final String EMAIL = "writer@test.com";
    static final String OTHER_EMAIL = "other@test.com";

    @Autowired
    PostService postService;
    @Autowired
    CommentService commentService;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    EntityManager entityManager;
    @Autowired
    JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        memberRepository.save(verified(new Member(EMAIL, "encoded", "작성자")));
        memberRepository.save(verified(new Member(OTHER_EMAIL, "encoded", "다른사람")));
    }

    private long postWith(String title) {
        return postService.create(EMAIL, new PostCreateRequest("FREE", title, "본문")).id();
    }

    private CommentResponse comment(long postId, Long parentId) {
        return commentService.create(OTHER_EMAIL, postId, new CommentCreateRequest("댓글", parentId));
    }

    private long commentCount(long postId) {
        entityManager.flush();
        entityManager.clear();
        return postService.findById(postId, null, "127.0.0.1").commentCount();
    }

    private List<String> titles(PostSort sort, String keyword) {
        entityManager.flush();
        entityManager.clear();
        return postService.findAll(null, null, keyword, null, sort, 0, 10).content().stream()
                .map(PostSummaryResponse::title).toList();
    }

    @Test
    void 새_글의_댓글_수는_0이고_댓글과_답글을_달면_함께_센다() {
        PostResponse created = postService.create(EMAIL, new PostCreateRequest("FREE", "제목", "본문"));
        assertThat(created.commentCount()).isZero();

        CommentResponse top = comment(created.id(), null);
        comment(created.id(), top.id());
        comment(created.id(), top.id());

        assertThat(commentCount(created.id())).isEqualTo(3);
    }

    @Test
    void 댓글을_달아도_지워도_글의_updatedAt은_바뀌지_않는다() {
        long postId = postWith("제목");
        entityManager.flush();
        Object before = jdbcTemplate.queryForObject("select updated_at from post where id = ?", Object.class, postId);

        CommentResponse top = comment(postId, null);
        commentService.delete(OTHER_EMAIL, top.id());
        entityManager.flush();

        assertThat(jdbcTemplate.queryForObject("select updated_at from post where id = ?", Object.class, postId))
                .isEqualTo(before);
    }

    @Test
    void 댓글과_답글을_지우면_수가_줄어든다() {
        long postId = postWith("제목");
        CommentResponse top = comment(postId, null);
        CommentResponse reply = comment(postId, top.id());
        CommentResponse lone = comment(postId, null);

        commentService.delete(OTHER_EMAIL, lone.id()); // 답글 없는 댓글
        assertThat(commentCount(postId)).isEqualTo(2);
        commentService.delete(OTHER_EMAIL, reply.id()); // 답글
        assertThat(commentCount(postId)).isEqualTo(1);
    }

    @Test
    void 답글이_있는_댓글을_지워_삭제_표시되면_1_줄고_답글은_그대로_센다() {
        long postId = postWith("제목");
        CommentResponse top = comment(postId, null);
        CommentResponse reply = comment(postId, top.id());
        comment(postId, top.id());
        assertThat(commentCount(postId)).isEqualTo(3);

        commentService.delete(OTHER_EMAIL, top.id());
        assertThat(commentCount(postId)).isEqualTo(2);

        commentService.delete(OTHER_EMAIL, reply.id());
        assertThat(commentCount(postId)).isEqualTo(1);
    }

    @Test
    void 글_목록_응답과_수정_응답에도_댓글_수가_담긴다() {
        long postId = postWith("제목");
        comment(postId, null);
        comment(postId, null);
        entityManager.flush();
        entityManager.clear();

        PageResponse<PostSummaryResponse> list = postService.findAll(null, null, null, null, PostSort.LATEST, 0, 10);
        PostResponse updated = postService.update(EMAIL, postId, new PostUpdateRequest(null, "새 제목", "새 본문"));
        PageResponse<PostSummaryResponse> mine = postService.findMine(EMAIL, 0, 10);

        assertThat(list.content().get(0).commentCount()).isEqualTo(2);
        assertThat(updated.commentCount()).isEqualTo(2);
        assertThat(mine.content().get(0).commentCount()).isEqualTo(2);
    }

    @Test
    void 댓글순_정렬은_댓글_많은_순이고_값이_같으면_최신_글이_먼저이며_검색과_함께_쓴다() {
        long first = postWith("스프링 첫째");
        long second = postWith("스프링 둘째");
        long third = postWith("다른 셋째");
        comment(first, null);
        comment(first, null);
        comment(second, null);
        assertThat(titles(PostSort.COMMENTS, null)).containsExactly("스프링 첫째", "스프링 둘째", "다른 셋째");

        // 수가 같으면 최신 글 먼저
        comment(second, null);
        comment(third, null);
        comment(third, null);
        assertThat(titles(PostSort.COMMENTS, null)).containsExactly("다른 셋째", "스프링 둘째", "스프링 첫째");

        assertThat(titles(PostSort.COMMENTS, "스프링")).containsExactly("스프링 둘째", "스프링 첫째");
        assertThat(PostSort.from("comments")).isEqualTo(PostSort.COMMENTS);
    }

    @Test
    void 마이그레이션의_채우기는_삭제_표시되지_않은_댓글만_센다() throws IOException {
        long postId = postWith("제목");
        CommentResponse top = comment(postId, null);
        comment(postId, top.id());
        comment(postId, null);
        commentService.delete(OTHER_EMAIL, top.id()); // 삭제 표시(답글이 있음)
        entityManager.flush();
        jdbcTemplate.update("update post set comment_count = 99");

        String sql = new String(new ClassPathResource("db/migration/V7__comment_count.sql").getInputStream()
                .readAllBytes(), StandardCharsets.UTF_8);
        String backfill = Arrays.stream(sql.split(";"))
                .map(s -> s.lines().filter(l -> !l.strip().startsWith("--")).reduce("", (a, b) -> a + " " + b).strip())
                .filter(s -> s.startsWith("update post set comment_count"))
                .findFirst().orElseThrow();
        jdbcTemplate.update(backfill);

        assertThat(jdbcTemplate.queryForObject("select comment_count from post where id = ?", Long.class, postId))
                .isEqualTo(2);
    }
}
