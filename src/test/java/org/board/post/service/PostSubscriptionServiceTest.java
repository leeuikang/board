package org.board.post.service;

import jakarta.persistence.EntityManager;
import org.board.audit.service.AdminAuditLogService;
import org.board.board.repository.BoardRepository;
import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.service.CommentService;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.MemberBlock;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.notification.domain.NotificationSetting;
import org.board.notification.domain.NotificationType;
import org.board.notification.dto.NotificationResponse;
import org.board.notification.repository.NotificationSettingRepository;
import org.board.notification.service.MentionNotifier;
import org.board.notification.service.NotificationService;
import org.board.post.domain.Bookmark;
import org.board.post.domain.Post;
import org.board.post.domain.PostSubscription;
import org.board.post.dto.SubscribedPostResponse;
import org.board.post.repository.BookmarkRepository;
import org.board.post.repository.PostRepository;
import org.board.post.repository.PostSubscriptionRepository;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.board.member.MemberFixtures.verified;
import static org.board.notification.domain.NotificationType.COMMENT;
import static org.board.notification.domain.NotificationType.MENTION;
import static org.board.notification.domain.NotificationType.REPLY;
import static org.board.notification.domain.NotificationType.SUBSCRIBED_COMMENT;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 글 구독과 구독 알림(docs/61). 알림은 댓글 작성에서 만들어지므로 CommentService로 만든다. */
@DataJpaTest(properties = {"spring.jpa.properties.hibernate.generate_statistics=true", "board.write-limit.comment=1000"})
@Import({PostSubscriptionService.class, NotificationService.class, CommentService.class, AdminAuditLogService.class,
        SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class PostSubscriptionServiceTest {

    @Autowired
    PostSubscriptionService subscriptionService;
    @Autowired
    PostSubscriptionRepository subscriptionRepository;
    @Autowired
    NotificationService notificationService;
    @Autowired
    NotificationSettingRepository settingRepository;
    @Autowired
    CommentService commentService;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    MemberBlockRepository blockRepository;
    @Autowired
    BookmarkRepository bookmarkRepository;
    @Autowired
    PostRepository postRepository;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    EntityManager entityManager;

    Member writer;
    Member reader;
    Member commenter;
    Long postId;

    @BeforeEach
    void setUp() {
        writer = member("writer");
        reader = member("reader");
        commenter = member("commenter");
        postId = post("글");
    }

    private Member member(String name) {
        return memberRepository.save(verified(new Member(name + "@subscription.com", "encoded", name)));
    }

    private Long post(String title) {
        return postRepository.save(new Post(title, "본문", writer, boardRepository.findByCode("FREE").orElseThrow()))
                .getId();
    }

    private CommentResponse comment(Member member, Long parentId, Long... mentionIds) {
        return commentService.create(member.getEmail(), postId,
                new CommentCreateRequest("댓글", parentId, List.of(mentionIds)));
    }

    private List<NotificationResponse> notifications(Member member) {
        entityManager.flush();
        entityManager.clear();
        return notificationService.findMine(member.getEmail(), 0, 50).content();
    }

    private List<NotificationType> types(Member member) {
        return notifications(member).stream().map(NotificationResponse::type).toList();
    }

    private void subscribe(Member member) {
        subscriptionService.subscribe(member.getEmail(), postId);
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    @Test
    void 구독과_취소는_멱등이다() {
        subscribe(reader);
        subscribe(reader);
        assertThat(subscriptionRepository.count()).isEqualTo(1);

        subscriptionService.unsubscribe(reader.getEmail(), postId);
        subscriptionService.unsubscribe(reader.getEmail(), postId);
        assertThat(subscriptionRepository.count()).isZero();
    }

    @Test
    void 내_글은_400_없는_글은_404_없는_회원은_401이다() {
        assertThat(errorOf(() -> subscribe(writer))).isEqualTo(ErrorCode.CANNOT_SUBSCRIBE_OWN_POST);
        assertThat(errorOf(() -> subscriptionService.subscribe(reader.getEmail(), 999_999L)))
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
        assertThat(errorOf(() -> subscriptionService.unsubscribe(reader.getEmail(), 999_999L)))
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
        assertThat(errorOf(() -> subscriptionService.subscribe("none@subscription.com", postId)))
                .isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(errorOf(() -> subscriptionService.unsubscribe("none@subscription.com", postId)))
                .isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(errorOf(() -> subscriptionService.findMine("none@subscription.com", 0, 10)))
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 한도에서_새_구독은_409지만_이미_구독한_글은_그대로_된다() {
        for (int i = 0; i < PostSubscriptionService.MAX_SUBSCRIPTIONS - 1; i++) {
            subscriptionRepository.save(new PostSubscription(postRepository.getReferenceById(post("글" + i)), reader));
        }
        subscribe(reader); // 1,000번째
        Long another = post("하나 더");

        assertThat(errorOf(() -> subscriptionService.subscribe(reader.getEmail(), another)))
                .isEqualTo(ErrorCode.SUBSCRIPTION_LIMIT_EXCEEDED);
        subscribe(reader);
        assertThat(subscriptionRepository.countByMemberId(reader.getId()))
                .isEqualTo(PostSubscriptionService.MAX_SUBSCRIPTIONS);
    }

    @Test
    void 구독한_글에_댓글이_달리면_알림이_생기고_취소하면_생기지_않는다() {
        subscribe(reader);
        CommentResponse created = comment(commenter, null);

        assertThat(notifications(reader)).singleElement().satisfies(n -> {
            assertThat(n.type()).isEqualTo(SUBSCRIBED_COMMENT);
            assertThat(n.postId()).isEqualTo(postId);
            assertThat(n.commentId()).isEqualTo(created.id());
            assertThat(n.actor()).isEqualTo("commenter");
            assertThat(n.actorId()).isEqualTo(commenter.getId());
            assertThat(n.createdAt()).isNotNull();
            assertThat(n.read()).isFalse();
        });

        notificationService.readAll(reader.getEmail());
        subscriptionService.unsubscribe(reader.getEmail(), postId);
        comment(commenter, null);
        assertThat(notifications(reader)).hasSize(1);
    }

    @Test
    void 안_읽은_구독_알림은_글마다_하나이고_읽은_뒤의_댓글부터_다시_알린다() {
        subscribe(reader);
        CommentResponse first = comment(commenter, null);
        comment(commenter, null);
        assertThat(notifications(reader)).extracting(NotificationResponse::commentId).containsExactly(first.id());

        notificationService.readAll(reader.getEmail());
        CommentResponse third = comment(commenter, null);
        comment(commenter, null);
        assertThat(notifications(reader)).extracting(NotificationResponse::commentId)
                .containsExactly(third.id(), first.id());
    }

    @Test
    void 다른_글의_안_읽은_구독_알림이나_같은_글의_다른_알림은_새_구독_알림을_막지_않는다() {
        subscribe(reader);
        comment(commenter, null, reader.getId()); // 같은 글의 안 읽은 멘션
        comment(commenter, null);
        postId = post("다른 글");
        subscribe(reader);
        comment(commenter, null);

        assertThat(types(reader)).containsExactly(SUBSCRIBED_COMMENT, SUBSCRIBED_COMMENT, MENTION);
    }

    @Test
    void 안_읽은_알림의_댓글이_지워지면_알림도_지워지고_다음_댓글부터_다시_알린다() {
        subscribe(reader);
        CommentResponse first = comment(commenter, null);
        comment(writer, first.id()); // 답글이 있어 삭제 표시만 된다
        entityManager.flush();
        entityManager.clear();
        commentService.delete(commenter.getEmail(), first.id());
        assertThat(notifications(reader)).isEmpty();

        comment(commenter, null);
        assertThat(types(reader)).containsExactly(SUBSCRIBED_COMMENT);
    }

    @Test
    void 쓴_본인과_쓴_회원을_차단한_회원과_이_종류를_끈_회원은_받지_않는다() {
        Member blocker = member("blocker");
        Member blocked = member("blocked");
        Member off = member("off");
        Member otherOff = member("otheroff");
        for (Member m : List.of(reader, commenter, blocker, blocked, off, otherOff)) {
            subscribe(m);
        }
        blockRepository.save(new MemberBlock(blocker, commenter));
        blockRepository.save(new MemberBlock(commenter, blocked)); // 반대 방향은 상관없다
        settingRepository.save(new NotificationSetting(off, SUBSCRIBED_COMMENT));
        settingRepository.save(new NotificationSetting(otherOff, COMMENT)); // 다른 종류를 끈 것은 상관없다

        comment(commenter, null);

        for (Member m : List.of(commenter, blocker, off)) {
            assertThat(types(m)).as(m.getNickname()).isEmpty();
        }
        for (Member m : List.of(reader, blocked, otherOff)) {
            assertThat(types(m)).as(m.getNickname()).containsExactly(SUBSCRIBED_COMMENT);
        }
    }

    @Test
    void 글_작성자는_COMMENT만_멘션된_구독자는_MENTION만_받고_멘션을_껐으면_아무것도_받지_않는다() {
        Member mentionOff = member("mentionoff");
        settingRepository.save(new NotificationSetting(mentionOff, MENTION));
        Member other = member("other");
        for (Member m : List.of(reader, mentionOff, other)) {
            subscribe(m);
        }

        comment(commenter, null, reader.getId(), mentionOff.getId());

        assertThat(types(writer)).containsExactly(COMMENT);
        assertThat(types(reader)).containsExactly(MENTION);
        assertThat(types(mentionOff)).isEmpty();
        assertThat(types(other)).containsExactly(SUBSCRIBED_COMMENT);
    }

    @Test
    void 답글은_구독자에게_알리지_않는다() {
        CommentResponse top = comment(commenter, null);
        subscribe(reader);

        comment(writer, top.id());

        assertThat(types(reader)).isEmpty();
        assertThat(types(commenter)).containsExactly(REPLY);
    }

    @Test
    void 댓글을_써도_그_글을_구독하지_않는다() {
        comment(reader, null);

        assertThat(subscriptionRepository.count()).isZero();
        comment(commenter, null);
        assertThat(types(reader)).isEmpty();
    }

    @Test
    void 숨긴_글은_구독하고_취소할_수_있지만_알리지_않고_목록에서_빠지며_숨김이_풀리면_다시_된다() {
        postRepository.hide(postId, LocalDateTime.now());
        entityManager.clear();
        subscribe(reader);
        comment(commenter, null);

        assertThat(types(reader)).isEmpty();
        assertThat(types(writer)).containsExactly(COMMENT); // 글 작성자의 알림은 지금과 같다
        assertThat(subscriptionService.findMine(reader.getEmail(), 0, 10).content()).isEmpty();

        postRepository.unhide(postId);
        entityManager.clear();
        comment(commenter, null);
        assertThat(types(reader)).containsExactly(SUBSCRIBED_COMMENT);
        assertThat(subscriptionService.findMine(reader.getEmail(), 0, 10).content()).hasSize(1);

        postRepository.hide(postId, LocalDateTime.now());
        entityManager.clear();
        subscriptionService.unsubscribe(reader.getEmail(), postId);
        assertThat(subscriptionRepository.count()).isZero();
    }

    @Test
    void 내_구독_목록은_내_것만_최근_구독_순이고_좋아요_스크랩_여부와_구독_시각을_담는다() {
        Long second = post("둘째");
        Long third = post("셋째");
        subscriptionService.subscribe(reader.getEmail(), third);
        subscriptionService.subscribe(reader.getEmail(), postId);
        subscriptionService.subscribe(reader.getEmail(), second);
        subscriptionService.subscribe(commenter.getEmail(), third);
        bookmarkRepository.save(new Bookmark(postRepository.getReferenceById(postId), reader));
        entityManager.flush();
        entityManager.clear();

        var page0 = subscriptionService.findMine(reader.getEmail(), 0, 2);

        assertThat(page0.content()).extracting(SubscribedPostResponse::title).containsExactly("둘째", "글");
        assertThat(page0.content()).extracting(SubscribedPostResponse::bookmarked).containsExactly(false, true);
        assertThat(page0.content()).allMatch(row -> !row.liked() && row.subscribedAt() != null);
        assertThat(page0.totalElements()).isEqualTo(3);
        assertThat(subscriptionService.findMine(reader.getEmail(), 1, 2).content())
                .extracting(SubscribedPostResponse::title).containsExactly("셋째");
    }

    @Test
    void 글을_지우면_구독도_DB의_CASCADE로_함께_지워진다() {
        subscribe(reader);
        entityManager.flush();
        entityManager.clear();

        postRepository.deleteById(postId);
        entityManager.flush();

        assertThat(subscriptionRepository.count()).isZero();
    }

    @Test
    void 댓글_작성의_쿼리_수는_구독자_수와_상관없이_일정하다() {
        comment(commenter, null); // 첫 작성의 준비 쿼리를 빼고 잰다
        subscribe(reader);
        long one = statementsOf(() -> comment(commenter, null));

        List<Member> many = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            many.add(member("many" + i));
            subscribe(many.get(i));
        }
        long twenty = statementsOf(() -> comment(commenter, null));

        assertThat(twenty).isEqualTo(one);
        assertThat(many).allSatisfy(m -> assertThat(types(m)).containsExactly(SUBSCRIBED_COMMENT));
    }

    @Test
    void 구독_목록의_쿼리_수는_구독_수와_상관없이_일정하다() {
        subscribe(reader);
        long one = statementsOf(() -> subscriptionService.findMine(reader.getEmail(), 0, 10));

        for (int i = 0; i < 8; i++) {
            Member author = member("author" + i);
            Long id = postRepository.save(new Post("글" + i, "본문", author,
                    boardRepository.findByCode("FREE").orElseThrow())).getId();
            subscriptionService.subscribe(reader.getEmail(), id);
        }
        long nine = statementsOf(() -> assertThat(subscriptionService.findMine(reader.getEmail(), 0, 10).content())
                .hasSize(9));

        assertThat(nine).isEqualTo(one);
    }

    private long statementsOf(Runnable action) {
        entityManager.flush();
        entityManager.clear();
        Statistics stats = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        action.run();
        entityManager.flush();
        return stats.getPrepareStatementCount();
    }
}
