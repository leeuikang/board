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
import org.board.member.domain.MemberBlock;
import org.board.member.domain.Role;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.poll.service.PollService;
import org.board.post.domain.Post;
import org.board.post.domain.PostPeriod;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 인기 글(docs/34)과 게시판별 인기 글(docs/47). */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, PostService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class PostPopularServiceTest {

    static final String VIEWER = "viewer@test.com";

    @Autowired
    PostService postService;
    @Autowired
    PostRepository postRepository;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    MemberBlockRepository memberBlockRepository;
    @Autowired
    EntityManager entityManager;

    Member writer;

    @BeforeEach
    void setUp() {
        writer = memberRepository.save(new Member("writer@test.com", "encoded", "작성자"));
    }

    private Long post(Member member, String boardCode, String title, long likes) {
        Long id = postRepository.save(new Post(title, "본문", member, boardRepository.findByCode(boardCode).orElseThrow()))
                .getId();
        postRepository.addLikeCount(id, likes);
        return id;
    }

    private Long post(String title, long likes) {
        return post(writer, "FREE", title, likes);
    }

    private void writtenDaysAgo(Long id, long days) {
        entityManager.flush();
        entityManager.createNativeQuery("update post set created_at = ? where id = ?")
                .setParameter(1, LocalDateTime.now().minusDays(days)).setParameter(2, id).executeUpdate();
    }

    private List<String> popular(String viewerEmail, PostPeriod period, int size) {
        return popularIn(viewerEmail, null, period, size);
    }

    private List<String> popularIn(String viewerEmail, String boardCode, PostPeriod period, int size) {
        entityManager.flush();
        entityManager.clear();
        return postService.findPopular(viewerEmail, boardCode, period, size).stream().map(PostSummaryResponse::title).toList();
    }

    @Test
    void 좋아요_많은_순이고_같으면_최신_글이_먼저다() {
        post("하나", 1);
        post("셋", 3);
        post("셋 나중", 3);
        post("둘", 2);

        assertThat(popular(null, PostPeriod.WEEK, 10)).containsExactly("셋 나중", "셋", "둘", "하나");
    }

    @Test
    void 기간_안에_작성된_글만_나온다() {
        writtenDaysAgo(post("2일 전", 5), 2);
        writtenDaysAgo(post("10일 전", 5), 10);
        writtenDaysAgo(post("40일 전", 5), 40);
        post("방금", 1);

        assertThat(popular(null, PostPeriod.DAY, 10)).containsExactly("방금");
        assertThat(popular(null, PostPeriod.WEEK, 10)).containsExactly("2일 전", "방금");
        assertThat(popular(null, PostPeriod.MONTH, 10)).containsExactly("10일 전", "2일 전", "방금"); // 좋아요가 같으면 id 큰 글이 먼저
    }

    @Test
    void size만큼만_돌려준다() {
        for (int i = 1; i <= 5; i++) {
            post("좋아요" + i, i);
        }

        assertThat(popular(null, PostPeriod.WEEK, 3)).containsExactly("좋아요5", "좋아요4", "좋아요3");
    }

    @Test
    void 좋아요가_없는_글은_빠져_목록이_비어_있을_수_있다() {
        post("좋아요 없음", 0);

        assertThat(popular(null, PostPeriod.WEEK, 10)).isEmpty();
    }

    @Test
    void 공지_게시판의_글과_신고로_숨긴_글은_빠진다() {
        Member admin = new Member("admin@test.com", "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        post(admin, "NOTICE", "공지", 9);
        postRepository.hide(post("숨김", 9), LocalDateTime.now());
        post(writer, "QNA", "질문", 1);

        assertThat(popular(null, PostPeriod.WEEK, 10)).containsExactly("질문");
    }

    @Test
    void 로그인했으면_차단한_회원의_글이_빠진다() {
        Member viewer = memberRepository.save(new Member(VIEWER, "encoded", "나"));
        Member blocked = memberRepository.save(new Member("blocked@test.com", "encoded", "차단"));
        memberBlockRepository.save(new MemberBlock(viewer, blocked));
        post(blocked, "FREE", "차단한 회원의 글", 9);
        post("보이는 글", 1);

        assertThat(popular(VIEWER, PostPeriod.WEEK, 10)).containsExactly("보이는 글");
        assertThat(popular(null, PostPeriod.WEEK, 10)).containsExactly("차단한 회원의 글", "보이는 글");
    }

    @Test
    void 탈퇴한_회원의_글은_남는다() {
        post("탈퇴한 회원의 글", 1);
        entityManager.flush();
        entityManager.clear();
        Member withdrawn = memberRepository.findById(writer.getId()).orElseThrow();
        withdrawn.withdraw("unusable");

        assertThat(popular(null, PostPeriod.WEEK, 10)).containsExactly("탈퇴한 회원의 글");
    }

    @Test
    void 게시판을_고르면_그_게시판의_글만_같은_기간_순서_제외_조건으로_size개다() {
        post(writer, "FREE", "자유", 9);
        post(writer, "QNA", "질문 하나", 1);
        post(writer, "QNA", "질문 셋", 3);
        post(writer, "QNA", "질문 셋 나중", 3);
        post(writer, "QNA", "좋아요 없음", 0);
        postRepository.hide(post(writer, "QNA", "숨김", 9), LocalDateTime.now());
        writtenDaysAgo(post(writer, "QNA", "10일 전", 9), 10);

        assertThat(popularIn(null, "QNA", PostPeriod.WEEK, 10)).containsExactly("질문 셋 나중", "질문 셋", "질문 하나");
        assertThat(popularIn(null, "QNA", PostPeriod.WEEK, 2)).containsExactly("질문 셋 나중", "질문 셋");
        assertThat(popularIn(null, "QNA", PostPeriod.MONTH, 1)).containsExactly("10일 전");
    }

    @Test
    void board를_빼거나_비우면_공지_게시판을_뺀_전체다() {
        Member admin = new Member("admin@test.com", "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        post(admin, "NOTICE", "공지", 9);
        post(writer, "FREE", "자유", 2);
        post(writer, "QNA", "질문", 1);

        assertThat(popularIn(null, null, PostPeriod.WEEK, 10)).containsExactly("자유", "질문");
        assertThat(popularIn(null, "", PostPeriod.WEEK, 10)).containsExactly("자유", "질문");
        assertThat(popularIn(null, " ", PostPeriod.WEEK, 10)).containsExactly("자유", "질문");
    }

    @Test
    void 없는_게시판은_400이다() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> postService.findPopular(null, "NONE", PostPeriod.WEEK, 10));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_BOARD);
    }

    @Test
    void 공지_게시판을_고를_수_있고_차단과_무관하게_보이지만_다른_게시판은_차단한_회원의_글이_빠진다() {
        Member viewer = memberRepository.save(new Member(VIEWER, "encoded", "나"));
        Member admin = new Member("admin@test.com", "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        memberBlockRepository.save(new MemberBlock(viewer, admin));
        post(admin, "NOTICE", "차단한 관리자의 공지", 9);
        post(admin, "QNA", "차단한 관리자의 질문", 9);
        post(writer, "QNA", "보이는 질문", 1);

        assertThat(popularIn(VIEWER, "NOTICE", PostPeriod.WEEK, 10)).containsExactly("차단한 관리자의 공지");
        assertThat(popularIn(VIEWER, "QNA", PostPeriod.WEEK, 10)).containsExactly("보이는 질문");
        assertThat(popularIn(null, "QNA", PostPeriod.WEEK, 10)).containsExactly("차단한 관리자의 질문", "보이는 질문");
    }

    @Test
    void 쿼리_수는_글_수와_상관없이_일정하다() {
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        post("하나", 1);
        long few = queryCount(statistics);

        for (int i = 0; i < 8; i++) {
            Member member = memberRepository.save(new Member("m" + i + "@test.com", "encoded", "회원" + i));
            post(member, i % 2 == 0 ? "FREE" : "QNA", "글" + i, i + 1);
        }
        long many = queryCount(statistics);

        assertThat(many).isEqualTo(few);
    }

    private long queryCount(Statistics statistics) {
        entityManager.flush();
        entityManager.clear();
        statistics.clear();
        List<PostSummaryResponse> list = postService.findPopular(null, null, PostPeriod.WEEK, 10);
        list.forEach(p -> assertThat(p.author()).isNotNull()); // 작성자를 읽어도 쿼리가 늘지 않는다
        return statistics.getPrepareStatementCount();
    }
}
