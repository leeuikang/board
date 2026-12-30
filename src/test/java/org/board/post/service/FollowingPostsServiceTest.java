package org.board.post.service;

import jakarta.persistence.EntityManager;
import org.board.attachment.service.AttachmentService;
import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.board.repository.BoardRepository;
import org.board.global.config.JpaAuditingConfig;
import org.board.member.domain.Member;
import org.board.member.domain.MemberFollow;
import org.board.member.repository.MemberFollowRepository;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.notification.service.MentionNotifier;
import org.board.poll.service.PollService;
import org.board.post.domain.Bookmark;
import org.board.post.domain.Post;
import org.board.post.domain.PostLike;
import org.board.post.domain.PostTag;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.repository.BookmarkRepository;
import org.board.post.repository.PostLikeRepository;
import org.board.post.repository.PostRepository;
import org.board.post.repository.PostTagRepository;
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

/** 팔로우한 회원의 글(docs/60). */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, PostService.class, AttachmentService.class, LocalAttachmentStorage.class,
        ImageFiles.class, PollService.class, ViewCountDeduplicator.class, SecurityEventLogger.class,
        WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class FollowingPostsServiceTest {

    static final String EMAIL = "me@test.com";

    @Autowired
    PostService postService;
    @Autowired
    PostRepository postRepository;
    @Autowired
    PostLikeRepository postLikeRepository;
    @Autowired
    BookmarkRepository bookmarkRepository;
    @Autowired
    PostTagRepository postTagRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    MemberFollowRepository memberFollowRepository;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    EntityManager entityManager;

    Member me;
    Member followed;
    Member other;

    @BeforeEach
    void setUp() {
        me = member("me");
        followed = member("followed");
        other = member("other");
        memberFollowRepository.save(new MemberFollow(me, followed));
        memberFollowRepository.save(new MemberFollow(followed, other)); // 남의 팔로우
    }

    private Member member(String name) {
        return memberRepository.save(new Member(name + "@test.com", "encoded", name));
    }

    private Post post(Member member, String boardCode, String title) {
        return postRepository.save(new Post(title, "본문", member, boardRepository.findByCode(boardCode).orElseThrow()));
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private List<String> titles() {
        flushAndClear();
        return postService.findByFollower(EMAIL, 0, 10).content().stream().map(PostSummaryResponse::title).toList();
    }

    @Test
    void 팔로우한_회원의_글만_공지까지_최신순으로_나오고_취소하면_빠진다() {
        post(followed, "FREE", "첫 글");
        post(other, "FREE", "남 글");
        post(me, "FREE", "내 글");
        post(followed, "NOTICE", "공지");
        post(followed, "QNA", "질문");

        assertThat(titles()).containsExactly("질문", "공지", "첫 글");
        assertThat(postService.findByFollower(EMAIL, 1, 2).content()).extracting(PostSummaryResponse::title)
                .containsExactly("첫 글");

        memberFollowRepository.deleteByFollowerIdAndFollowedId(me.getId(), followed.getId());
        assertThat(titles()).isEmpty();
    }

    @Test
    void 숨긴_글과_탈퇴한_회원의_글은_나오지_않는다() {
        Post hidden = post(followed, "FREE", "숨긴 글");
        post(followed, "FREE", "보이는 글");
        postRepository.hide(hidden.getId(), LocalDateTime.now());
        assertThat(titles()).containsExactly("보이는 글");

        // 팔로우와 탈퇴가 정확히 겹쳐 팔로우 행이 남은 경우
        memberRepository.findById(followed.getId()).orElseThrow().withdraw("unusable");
        assertThat(titles()).isEmpty();
        assertThat(postService.findByFollower(EMAIL, 0, 10).totalElements()).isZero();
    }

    @Test
    void 글_요약에_내가_누른_좋아요와_스크랩과_태그가_담긴다() {
        Post plain = post(followed, "FREE", "그냥");
        Post marked = post(followed, "FREE", "표시");
        postLikeRepository.save(new PostLike(marked, me));
        bookmarkRepository.save(new Bookmark(marked, me));
        postLikeRepository.save(new PostLike(plain, other));
        postTagRepository.save(new PostTag(marked, "spring"));
        flushAndClear();

        List<PostSummaryResponse> posts = postService.findByFollower(EMAIL, 0, 10).content();

        assertThat(posts).extracting(PostSummaryResponse::liked).containsExactly(true, false);
        assertThat(posts).extracting(PostSummaryResponse::bookmarked).containsExactly(true, false);
        assertThat(posts).extracting(PostSummaryResponse::tags).containsExactly(List.of("spring"), List.of());
    }

    @Test
    void 쿼리_수는_팔로우_수와_글_수와_상관없이_일정하다() {
        post(followed, "FREE", "글1");
        post(followed, "FREE", "글2");
        long few = queryCount(1); // 전체 수 쿼리도 나가게 한 개만 읽는다

        for (int i = 0; i < 15; i++) {
            Member member = member("m" + i);
            memberFollowRepository.save(new MemberFollow(me, member));
            post(member, "FREE", "글");
        }

        assertThat(queryCount(10)).isEqualTo(few);
    }

    private long queryCount(int size) {
        flushAndClear();
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        assertThat(postService.findByFollower(EMAIL, 0, size).content()).hasSize(size);
        return statistics.getPrepareStatementCount();
    }
}
