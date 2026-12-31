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
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.notification.domain.NotificationType;
import org.board.notification.dto.NotificationResponse;
import org.board.notification.repository.NotificationSettingRepository;
import org.board.poll.service.PollService;
import org.board.post.dto.PostCreateRequest;
import org.board.post.service.PostService;
import org.board.post.service.ViewCountDeduplicator;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.board.member.MemberFixtures.verified;

/** 알림 설정(docs/39): 값 검증, 저장, 알림을 만들 때의 확인. */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({AdminAuditLogService.class, NotificationSettingService.class, NotificationService.class, PostService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class,
        CommentService.class, SecurityEventLogger.class, WriteRateLimiter.class, MentionNotifier.class,
        JpaAuditingConfig.class})
class NotificationSettingServiceTest {

    static final String WRITER = "writer@setting.com";
    static final String OWNER = "owner@setting.com";

    @Autowired
    NotificationSettingService settingService;
    @Autowired
    NotificationService notificationService;
    @Autowired
    PostService postService;
    @Autowired
    CommentService commentService;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    NotificationSettingRepository settingRepository;
    @Autowired
    EntityManager entityManager;

    Member writer;
    Member owner;
    List<Member> others = new ArrayList<>();

    @BeforeEach
    void setUp() {
        writer = memberRepository.save(verified(new Member(WRITER, "encoded", "작성자")));
        owner = memberRepository.save(verified(new Member(OWNER, "encoded", "글주인")));
        for (int i = 0; i < 5; i++) {
            others.add(memberRepository.save(verified(new Member("m" + i + "@setting.com", "encoded", "회원" + i))));
        }
    }

    private Map<NotificationType, Boolean> update(String email, Map<String, Object> changes) {
        return settingService.update(email, changes).settings();
    }

    private Long ownersPost() {
        return postService.create(OWNER, new PostCreateRequest("FREE", "제목", "본문")).id();
    }

    private CommentResponse comment(String email, Long postId, Long parentId, List<Long> mentionIds) {
        return commentService.create(email, postId, new CommentCreateRequest("댓글", parentId, mentionIds));
    }

    private List<NotificationType> types(Member member) {
        entityManager.flush();
        entityManager.clear();
        return notificationService.findMine(member.getEmail(), 0, 50).content().stream()
                .map(NotificationResponse::type).toList();
    }

    @Test
    void 바꾸지_않은_회원은_모든_종류가_켜져_있다() {
        assertThat(settingService.findMine(OWNER).settings()).containsExactly(
                Map.entry(NotificationType.COMMENT, true), Map.entry(NotificationType.REPLY, true),
                Map.entry(NotificationType.MENTION, true), Map.entry(NotificationType.REPORT_PROCESSED, true),
                Map.entry(NotificationType.SUBSCRIBED_COMMENT, true));
    }

    @Test
    void 준_종류만_바꾸고_모든_종류의_현재_값을_돌려준다() {
        assertThat(update(OWNER, Map.of("MENTION", false))).containsExactly(
                Map.entry(NotificationType.COMMENT, true), Map.entry(NotificationType.REPLY, true),
                Map.entry(NotificationType.MENTION, false), Map.entry(NotificationType.REPORT_PROCESSED, true),
                Map.entry(NotificationType.SUBSCRIBED_COMMENT, true));
        assertThat(update(OWNER, Map.of("COMMENT", false, "MENTION", false))).containsEntry(NotificationType.COMMENT, false)
                .containsEntry(NotificationType.REPLY, true).containsEntry(NotificationType.MENTION, false);
        assertThat(update(OWNER, Map.of("MENTION", true, "REPLY", true))).containsEntry(NotificationType.COMMENT, false)
                .containsEntry(NotificationType.REPLY, true).containsEntry(NotificationType.MENTION, true);
        assertThat(update(OWNER, Map.of())).containsEntry(NotificationType.COMMENT, false);

        entityManager.flush();
        entityManager.clear();
        assertThat(settingRepository.findTypesByMemberId(owner.getId())).containsExactly(NotificationType.COMMENT);
        assertThat(settingService.findMine(OWNER).settings()).containsEntry(NotificationType.COMMENT, false)
                .containsEntry(NotificationType.MENTION, true);
    }

    @Test
    void 모르는_종류나_boolean이_아닌_값은_INVALID_NOTIFICATION_SETTING이고_아무것도_바뀌지_않는다() {
        Map<String, Object> withNull = new HashMap<>();
        withNull.put("COMMENT", null);
        List<Map<String, Object>> invalid = List.of(
                Map.of("LIKE", false), Map.of("mention", false), Map.of("COMMENT", false, "LIKE", false),
                Map.of("COMMENT", "false"), Map.of("COMMENT", 0), Map.of("COMMENT", Map.of()), withNull);

        for (Map<String, Object> changes : invalid) {
            assertThatThrownBy(() -> settingService.update(OWNER, changes)).as("%s", changes)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.INVALID_NOTIFICATION_SETTING);
        }
        assertThat(settingRepository.count()).isZero();
    }

    @Test
    void 정지되거나_미인증인_회원도_바꿀_수_있다() {
        memberRepository.save(new Member("unverified@setting.com", "encoded", "미인증"));
        others.get(0).suspend(Instant.now().plus(1, ChronoUnit.DAYS), "사유", writer.getId());

        assertThat(update("unverified@setting.com", Map.of("COMMENT", false)))
                .containsEntry(NotificationType.COMMENT, false);
        assertThat(update(others.get(0).getEmail(), Map.of("COMMENT", false)))
                .containsEntry(NotificationType.COMMENT, false);
    }

    @Test
    void 없거나_탈퇴한_회원은_UNAUTHORIZED다() {
        String email = others.get(0).getEmail();
        others.get(0).withdraw("encoded");
        entityManager.flush();

        for (String target : List.of("none@setting.com", email)) {
            assertThatThrownBy(() -> settingService.update(target, Map.of("COMMENT", false)))
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.UNAUTHORIZED);
            assertThatThrownBy(() -> settingService.findMine(target))
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.UNAUTHORIZED);
        }
    }

    @Test
    void 끈_종류의_알림은_새로_생기지_않고_이미_받은_알림은_남으며_다시_켜도_끈_동안의_알림은_생기지_않는다() {
        Long postId = ownersPost();
        comment(WRITER, postId, null, null); // 켜진 동안의 댓글 알림
        assertThat(types(owner)).containsExactly(NotificationType.COMMENT);

        update(OWNER, Map.of("COMMENT", false));
        comment(WRITER, postId, null, null);
        assertThat(types(owner)).containsExactly(NotificationType.COMMENT); // 이미 받은 하나만

        update(OWNER, Map.of("COMMENT", true));
        comment(WRITER, postId, null, null);
        assertThat(types(owner)).containsExactly(NotificationType.COMMENT, NotificationType.COMMENT);
    }

    @Test
    void 답글_알림을_끄면_답글_알림만_생기지_않는다() {
        Long postId = ownersPost();
        CommentResponse top = comment(OWNER, postId, null, null);
        update(OWNER, Map.of("REPLY", false));

        comment(WRITER, postId, top.id(), null);
        comment(WRITER, postId, null, null);

        assertThat(types(owner)).containsExactly(NotificationType.COMMENT);
    }

    @Test
    void 멘션_알림을_끄면_글과_댓글의_멘션_알림이_생기지_않고_다른_회원은_받는다() {
        update(others.get(0).getEmail(), Map.of("MENTION", false));
        List<Long> mentions = List.of(others.get(0).getId(), others.get(1).getId());

        postService.create(WRITER, new PostCreateRequest("FREE", "제목", "본문", mentions));
        comment(WRITER, ownersPost(), null, mentions);

        assertThat(types(others.get(0))).isEmpty();
        assertThat(types(others.get(1))).containsExactly(NotificationType.MENTION, NotificationType.MENTION);
    }

    @Test
    void 댓글_알림을_끈_글_작성자를_그_댓글에서_멘션해도_멘션_알림으로_대신_받지_않는다() {
        update(OWNER, Map.of("COMMENT", false));

        comment(WRITER, ownersPost(), null, List.of(owner.getId()));

        assertThat(types(owner)).isEmpty();
    }

    @Test
    void 멘션의_설정_확인은_받는_회원_수와_상관없이_쿼리_한_번이다() {
        for (int i = 0; i < 5; i += 2) {
            update(others.get(i).getEmail(), Map.of("MENTION", false));
        }
        List<Long> all = others.stream().map(Member::getId).toList();
        postService.create(WRITER, new PostCreateRequest("FREE", "제목", "본문")); // 첫 작성의 준비 쿼리를 빼고 잰다

        long one = selectsOf(() -> postService.create(WRITER, new PostCreateRequest("FREE", "제목", "본문",
                List.of(all.get(0)))));
        long five = selectsOf(() -> postService.create(WRITER, new PostCreateRequest("FREE", "제목", "본문", all)));

        assertThat(five).isEqualTo(one);
        assertThat(types(others.get(1))).containsExactly(NotificationType.MENTION);
        assertThat(types(others.get(0))).isEmpty();
    }

    /** 실행한 문장 수에서 알림 저장(insert)을 뺀 수. */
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
