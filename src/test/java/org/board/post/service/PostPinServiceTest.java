package org.board.post.service;

import jakarta.persistence.EntityManager;
import org.board.attachment.service.AttachmentService;
import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.notification.service.MentionNotifier;
import org.board.board.repository.BoardRepository;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.Role;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.poll.service.PollService;
import org.board.post.domain.Post;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.repository.PostRepository;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 고정 공지(docs/24). */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, PostService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
@ExtendWith(OutputCaptureExtension.class)
class PostPinServiceTest {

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
        admin = new Member(ADMIN, "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        user = memberRepository.save(new Member(USER, "encoded", "회원"));
    }

    private Long post(String boardCode, String title) {
        return postRepository.save(new Post(title, "본문", user, boardRepository.findByCode(boardCode).orElseThrow()))
                .getId();
    }

    private List<String> notices(int size) {
        entityManager.flush();
        entityManager.clear();
        return postService.findNotices(null, size).stream().map(PostSummaryResponse::title).toList();
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    @Test
    void 고정한_글만_어느_게시판이든_고정_공지에_나온다() {
        Long free = post("FREE", "자유 고정");
        Long qna = post("QNA", "질문 고정");
        post("FREE", "고정 안 함");

        Long notice = postRepository.save(new Post("공지 고정", "본문", admin,
                boardRepository.findByCode("NOTICE").orElseThrow())).getId();

        postService.pin(ADMIN, free);
        postService.pin(ADMIN, qna);
        postService.pin(ADMIN, notice); // 전체 목록(23)에서 빠지는 관리자 전용 게시판의 글도 나온다

        assertThat(notices(10)).containsExactlyInAnyOrder("자유 고정", "질문 고정", "공지 고정");
    }

    @Test
    void 고정한_시각_최신순이라_오래된_글도_나중에_고정하면_맨_위다() {
        Long old = post("FREE", "오래된 글");
        Long recent = post("FREE", "최근 글");
        LocalDateTime now = LocalDateTime.now();
        // 시계 해상도와 무관하게 순서를 정하려고 시각을 직접 준다
        postRepository.pin(recent, now.minusMinutes(1));
        postRepository.pin(old, now);

        assertThat(notices(10)).containsExactly("오래된 글", "최근 글");
    }

    @Test
    void size만큼만_돌려준다() {
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < 5; i++) {
            postRepository.pin(post("FREE", "고정" + i), now.plusSeconds(i));
        }

        assertThat(notices(3)).containsExactly("고정4", "고정3", "고정2");
    }

    @Test
    void 이미_고정한_글을_다시_고정해도_고정_시각이_그대로라_순서가_바뀌지_않는다(CapturedOutput output) {
        Long first = post("FREE", "먼저");
        Long second = post("FREE", "나중");
        LocalDateTime now = LocalDateTime.now();
        postRepository.pin(first, now.minusMinutes(1));
        postRepository.pin(second, now);

        postService.pin(ADMIN, first);

        assertThat(notices(10)).containsExactly("나중", "먼저");
        assertThat(output).doesNotContain("event=POST_PINNED"); // 바뀐 것이 없으면 로그도 없다
    }

    @Test
    void 해제하면_빠지고_고정되지_않은_글을_해제해도_오류와_로그가_없다(CapturedOutput output) {
        Long id = post("FREE", "글");
        postService.pin(ADMIN, id);

        postService.unpin(ADMIN, id);
        postService.unpin(ADMIN, id);

        assertThat(notices(10)).isEmpty();
        // 실제로 해제된 첫 번째만 남는다
        assertThat(output.toString().split("event=POST_UNPINNED", -1)).hasSize(2);
    }

    @Test
    void 고정해도_해제해도_글의_수정_시각은_바뀌지_않는다() {
        Long id = post("FREE", "글");
        entityManager.flush();
        entityManager.clear();
        LocalDateTime updatedAt = postRepository.findById(id).orElseThrow().getUpdatedAt();

        postService.pin(ADMIN, id);
        entityManager.clear();
        assertThat(postRepository.findById(id).orElseThrow().getUpdatedAt()).isEqualTo(updatedAt);

        postService.unpin(ADMIN, id);
        entityManager.clear();
        assertThat(postRepository.findById(id).orElseThrow().getUpdatedAt()).isEqualTo(updatedAt);
    }

    @Test
    void 고정된_글을_지우면_고정_공지에서_빠진다() {
        Long id = post("FREE", "글");
        postService.pin(ADMIN, id);

        postService.delete(USER, id);

        assertThat(notices(10)).isEmpty();
    }

    @Test
    void 고정과_해제는_보안_로그에_남는다(CapturedOutput output) {
        Long id = post("FREE", "글");

        postService.pin(ADMIN, id);
        postService.unpin(ADMIN, id);

        assertThat(output).contains("event=POST_PINNED adminId=" + admin.getId() + " postId=" + id)
                .contains("event=POST_UNPINNED adminId=" + admin.getId() + " postId=" + id);
    }

    @Test
    void 관리자가_아니면_403_없는_글은_404_없는_회원은_401이다() {
        Long id = post("FREE", "글");

        assertThat(errorOf(() -> postService.pin(USER, id))).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(errorOf(() -> postService.unpin(USER, id))).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(errorOf(() -> postService.pin(ADMIN, 999L))).isEqualTo(ErrorCode.POST_NOT_FOUND);
        assertThat(errorOf(() -> postService.unpin(ADMIN, 999L))).isEqualTo(ErrorCode.POST_NOT_FOUND);
        assertThat(errorOf(() -> postService.pin("none@test.com", id))).isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(notices(10)).isEmpty();
    }

    @Test
    void 고정_공지_조회의_쿼리_수는_공지_수와_상관없이_일정하다() {
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        postService.pin(ADMIN, post("FREE", "하나"));
        long few = noticeQueryCount(statistics);

        for (int i = 0; i < 5; i++) {
            Member author = memberRepository.save(new Member("author" + i + "@test.com", "encoded", "작성자" + i));
            Long id = postRepository.save(new Post("글" + i, "본문", author,
                    boardRepository.findByCode(i % 2 == 0 ? "FREE" : "QNA").orElseThrow())).getId();
            postService.pin(ADMIN, id);
        }
        long many = noticeQueryCount(statistics);

        assertThat(many).isEqualTo(few);
    }

    private long noticeQueryCount(Statistics statistics) {
        entityManager.flush();
        entityManager.clear();
        statistics.clear();
        List<PostSummaryResponse> list = postService.findNotices(null, 10);
        assertThat(list).allMatch(p -> p.author() != null && p.board() != null);
        return statistics.getPrepareStatementCount();
    }
}
