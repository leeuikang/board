package org.board.notification.service;

import jakarta.persistence.EntityManager;
import org.board.attachment.service.AttachmentService;
import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.service.CommentService;
import org.board.global.config.JpaAuditingConfig;
import org.board.member.domain.Member;
import org.board.member.domain.MemberBlock;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.notification.domain.NotificationType;
import org.board.notification.dto.NotificationResponse;
import org.board.poll.service.PollService;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostResponse;
import org.board.post.service.PostService;
import org.board.post.service.ViewCountDeduplicator;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.board.member.MemberFixtures.verified;

/** 멘션 알림(docs/38). */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, NotificationService.class, PostService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, CommentService.class,
        SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class})
class MentionNotificationServiceTest {

    static final String WRITER = "writer@mention.com";

    @Autowired
    NotificationService notificationService;
    @Autowired
    PostService postService;
    @Autowired
    CommentService commentService;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    MemberBlockRepository memberBlockRepository;
    @Autowired
    EntityManager entityManager;

    Member writer;
    List<Member> others = new ArrayList<>();

    @BeforeEach
    void setUp() {
        writer = memberRepository.save(verified(new Member(WRITER, "encoded", "작성자")));
        for (int i = 0; i < 6; i++) {
            others.add(memberRepository.save(verified(new Member("m" + i + "@mention.com", "encoded", "회원" + i))));
        }
    }

    private PostResponse post(List<Long> mentionIds) {
        return postService.create(WRITER, new PostCreateRequest("FREE", "제목", "본문", mentionIds));
    }

    private CommentResponse comment(String email, Long postId, Long parentId, List<Long> mentionIds) {
        return commentService.create(email, postId, new CommentCreateRequest("댓글", parentId, mentionIds));
    }

    private List<NotificationResponse> list(Member member) {
        entityManager.flush();
        entityManager.clear();
        return notificationService.findMine(member.getEmail(), 0, 20).content();
    }

    private Long id(int i) {
        return others.get(i).getId();
    }

    @Test
    void 글에서_멘션하면_MENTION_알림이_생기고_commentId는_null이다() {
        PostResponse p = post(List.of(id(0)));

        assertThat(list(others.get(0))).singleElement().satisfies(n -> {
            assertThat(n.type()).isEqualTo(NotificationType.MENTION);
            assertThat(n.postId()).isEqualTo(p.id());
            assertThat(n.commentId()).isNull();
            assertThat(n.actor()).isEqualTo("작성자");
            assertThat(n.actorId()).isEqualTo(writer.getId());
        });
        assertThat(list(others.get(1))).isEmpty();
    }

    @Test
    void 댓글에서_멘션하면_commentId가_그_댓글이다() {
        PostResponse p = post(null);
        CommentResponse c = comment(WRITER, p.id(), null, List.of(id(0)));

        assertThat(list(others.get(0))).extracting(NotificationResponse::type, NotificationResponse::commentId)
                .containsExactly(tuple(NotificationType.MENTION, c.id()));
    }

    @Test
    void 자기_자신_없는_회원_탈퇴한_회원_차단한_회원은_받지_않고_같은_회원은_한_번만_받는다() {
        others.get(1).withdraw("encoded");
        memberBlockRepository.save(new MemberBlock(others.get(2), writer)); // 받을 회원이 쓴 사람을 차단
        memberBlockRepository.save(new MemberBlock(writer, others.get(3))); // 쓴 사람이 받을 회원을 차단(한쪽 방향이라 받음)

        post(List.of(writer.getId(), 99999L, id(1), id(2), id(0), id(3)));
        comment(WRITER, post(null).id(), null, List.of(id(0), id(0), id(0)));

        assertThat(list(others.get(0))).hasSize(2);
        assertThat(list(others.get(1))).isEmpty();
        assertThat(list(others.get(2))).isEmpty();
        assertThat(list(others.get(3))).hasSize(1);
        assertThat(list(writer)).isEmpty();
    }

    @Test
    void 이미_댓글이나_답글_알림을_받는_회원에게는_멘션_알림을_따로_보내지_않는다() {
        Member postAuthor = others.get(0);
        Long postId = postService.create(postAuthor.getEmail(), new PostCreateRequest("FREE", "제목", "본문")).id();

        CommentResponse top = comment(WRITER, postId, null, List.of(postAuthor.getId(), id(1)));
        comment(others.get(1).getEmail(), postId, top.id(), List.of(writer.getId(), postAuthor.getId()));

        // 글 작성자: 댓글 알림 하나 + 답글에서 불림(답글 알림은 댓글 작성자가 받으므로 멘션으로 받음)
        assertThat(list(postAuthor)).extracting(NotificationResponse::type)
                .containsExactlyInAnyOrder(NotificationType.COMMENT, NotificationType.MENTION);
        // 댓글 작성자: 답글 알림만(같은 답글의 멘션은 빠짐)
        assertThat(list(writer)).extracting(NotificationResponse::type).containsExactly(NotificationType.REPLY);
        assertThat(list(others.get(1))).extracting(NotificationResponse::type)
                .containsExactly(NotificationType.MENTION);
    }

    @Test
    void 글이나_댓글을_지우면_멘션_알림도_지워진다() {
        PostResponse p = post(List.of(id(0)));
        CommentResponse c = comment(WRITER, p.id(), null, List.of(id(1)));
        comment(WRITER, post(null).id(), null, List.of(id(2)));
        assertThat(list(others.get(1))).hasSize(1);

        commentService.delete(WRITER, c.id());
        assertThat(list(others.get(1))).isEmpty();
        postService.delete(WRITER, p.id());
        assertThat(list(others.get(0))).isEmpty();
        assertThat(list(others.get(2))).hasSize(1);
    }

    @Test
    void 작성의_조회_쿼리_수는_멘션_수와_상관없이_일정하다() {
        post(null); // 첫 작성의 준비 쿼리를 빼고 잰다
        long one = selectsOf(() -> post(List.of(id(0))));
        long five = selectsOf(() -> post(List.of(id(0), id(1), id(2), id(3), id(4))));
        long commentOne = selectsOf(() -> comment(WRITER, post(null).id(), null, List.of(id(0))));
        long commentFive = selectsOf(() -> comment(WRITER, post(null).id(), null,
                List.of(id(0), id(1), id(2), id(3), id(4))));

        assertThat(five).isEqualTo(one);
        assertThat(commentFive).isEqualTo(commentOne);
    }

    /** 실행한 문장 수에서 알림 저장(insert)을 뺀 수. 알림 행은 받는 회원 수만큼 저장된다. */
    private long selectsOf(Runnable action) {
        entityManager.flush();
        entityManager.clear();
        Statistics stats = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        action.run();
        entityManager.flush();
        return stats.getPrepareStatementCount() - stats.getEntityInsertCount();
    }
}
