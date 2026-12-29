package org.board.global.config;

import org.board.board.repository.BoardRepository;
import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.repository.MemberTokenRepository;
import org.board.notification.domain.Notification;
import org.board.notification.domain.NotificationType;
import org.board.notification.repository.NotificationRepository;
import org.board.notification.service.NotificationService;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.report.repository.MessageReportRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/** 예약 작업(docs/25): 세션 모드(기본)에서도 등록되고, 보관 기간·실행 시각은 설정으로 바뀐다. */
@SpringBootTest(properties = {
        "board.notification.read-retention=1d",
        "board.notification.cleanup-cron=0 15 2 * * *"
})
public class SchedulingIntegrationTest {

    @Autowired
    ScheduledTaskHolder scheduledTaskHolder;
    @Autowired
    NotificationService notificationService;
    /** 등록된 작업을 실행할 때 삭제가 어떤 트랜잭션 안에서 불리는지 보려고 감싼다. 감싸지 않은 메서드는 그대로 동작하고, 테스트마다 초기화된다. */
    @MockitoSpyBean
    NotificationRepository notificationRepository;
    /** 메일 토큰 정리(docs/28)도 같은 방법으로 트랜잭션을 본다. */
    @MockitoSpyBean
    MemberTokenRepository memberTokenRepository;
    /** 쪽지 신고의 내용 정리(docs/57)도 같은 방법으로 트랜잭션을 본다. */
    @MockitoSpyBean
    MessageReportRepository messageReportRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    PostRepository postRepository;
    @Autowired
    CommentRepository commentRepository;
    @Autowired
    BoardRepository boardRepository;

    /** 예약된 메서드 이름(패키지.클래스.메서드) → cron 식. 실행기는 감싸여 있어도 toString이 메서드 이름이다. */
    public static Map<String, String> cronTasks(ScheduledTaskHolder holder) {
        return holder.getScheduledTasks().stream()
                .map(ScheduledTask::getTask)
                .filter(CronTask.class::isInstance)
                .map(CronTask.class::cast)
                .collect(Collectors.toMap(task -> task.getRunnable().toString(), CronTask::getExpression));
    }

    public static final String NOTIFICATION_CLEANUP = "org.board.notification.service.NotificationService.deleteOldRead";
    public static final String AUDIT_LOG_CLEANUP = "org.board.audit.service.AdminAuditLogService.deleteOld";
    public static final String REFRESH_TOKEN_CLEANUP = "org.board.member.service.RefreshTokenService.deleteExpired";
    public static final String MEMBER_TOKEN_CLEANUP = "org.board.member.service.PasswordResetService.deleteUnusableTokens";
    public static final String ATTACHMENT_CLEANUP = "org.board.attachment.service.AttachmentService.deleteOrphans";
    public static final String MESSAGE_REPORT_CLEANUP = "org.board.report.service.MessageReportService.clearOldContent";

    @Test
    void 세션_모드에서도_알림_정리가_설정한_시각으로_등록되고_리프레시_토큰_정리는_없다() {
        assertThat(cronTasks(scheduledTaskHolder))
                .containsEntry(NOTIFICATION_CLEANUP, "0 15 2 * * *")
                .containsEntry(MEMBER_TOKEN_CLEANUP, "0 0 5 * * *") // 메일 토큰 정리(docs/28)
                .containsEntry(AUDIT_LOG_CLEANUP, "0 45 4 * * *") // 관리자 작업 기록 정리(docs/40)
                .containsEntry(ATTACHMENT_CLEANUP, "0 15 * * * *") // 고아 첨부 정리(docs/42)
                .containsEntry(MESSAGE_REPORT_CLEANUP, "0 15 5 * * *") // 처리된 쪽지 신고의 내용 정리(docs/57)
                .doesNotContainKey(REFRESH_TOKEN_CLEANUP);
    }

    @Test
    @Transactional
    void 보관_기간을_설정으로_바꾸면_그_기간이_지난_읽은_알림을_지운다() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 1, 2, 15);
        Member writer = memberRepository.save(new Member("schedule-writer@test.com", "encoded", "예약작성자"));
        Member actor = memberRepository.save(new Member("schedule-actor@test.com", "encoded", "예약행동"));
        Post post = postRepository.save(new Post("제목", "본문", writer, boardRepository.findByCode("FREE").orElseThrow()));
        Long old = notify(writer, post, actor);
        Long recent = notify(writer, post, actor);
        notificationRepository.markRead(old, writer.getId(), now.minusDays(1).minusSeconds(1));
        notificationRepository.markRead(recent, writer.getId(), now.minusHours(23));

        assertThat(notificationService.deleteOldRead(now)).isEqualTo(1);
        assertThat(notificationRepository.findById(old)).isEmpty();
        assertThat(notificationRepository.findById(recent)).isPresent();
    }

    /**
     * 스케줄러가 부르는 그대로 등록된 작업을 실행한다. 인자 없는 deleteOldRead()가 트랜잭션 프록시를 거치지 않으면
     * 클래스의 읽기 전용 트랜잭션이나 저장소 기본 트랜잭션에서 삭제하게 된다. 그래서 이 테스트에는 테스트 트랜잭션을 두지 않는다.
     */
    @Test
    void 등록된_알림_정리_작업은_읽기_쓰기_트랜잭션_안에서_지운다() {
        AtomicBoolean readWriteTransaction = new AtomicBoolean();
        doAnswer(invocation -> {
            readWriteTransaction.set(TransactionSynchronizationManager.isActualTransactionActive()
                    && !TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            return 0; // 실제 삭제는 다른 테스트가 확인한다. 여기서는 데이터를 남기지 않는다
        }).when(notificationRepository).deleteReadBefore(any());

        scheduledTaskHolder.getScheduledTasks().stream()
                .map(ScheduledTask::getTask)
                .filter(task -> NOTIFICATION_CLEANUP.equals(task.getRunnable().toString()))
                .findFirst().orElseThrow()
                .getRunnable().run();

        // H2는 읽기 전용 트랜잭션에서도 삭제를 막지 않지만, PostgreSQL은 막는다. 그래서 트랜잭션 상태를 직접 본다
        assertThat(readWriteTransaction).isTrue();
    }

    /** 알림 정리와 같다: 클래스가 읽기 전용 트랜잭션인 PasswordResetService의 예약 작업도 읽기·쓰기 트랜잭션에서 지운다. */
    @Test
    void 등록된_메일_토큰_정리_작업은_읽기_쓰기_트랜잭션_안에서_지운다() {
        AtomicBoolean readWriteTransaction = new AtomicBoolean();
        doAnswer(invocation -> {
            readWriteTransaction.set(TransactionSynchronizationManager.isActualTransactionActive()
                    && !TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            return 0;
        }).when(memberTokenRepository).deleteUnusable(any());

        scheduledTaskHolder.getScheduledTasks().stream()
                .map(ScheduledTask::getTask)
                .filter(task -> MEMBER_TOKEN_CLEANUP.equals(task.getRunnable().toString()))
                .findFirst().orElseThrow()
                .getRunnable().run();

        assertThat(readWriteTransaction).isTrue();
    }

    /** 알림 정리와 같다: 쪽지 신고의 내용 정리(docs/57)도 읽기·쓰기 트랜잭션에서 비운다. */
    @Test
    void 등록된_쪽지_신고_내용_정리_작업은_읽기_쓰기_트랜잭션_안에서_비운다() {
        AtomicBoolean readWriteTransaction = new AtomicBoolean();
        doAnswer(invocation -> {
            readWriteTransaction.set(TransactionSynchronizationManager.isActualTransactionActive()
                    && !TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            return 0;
        }).when(messageReportRepository).clearContentProcessedBefore(any(), any());

        scheduledTaskHolder.getScheduledTasks().stream()
                .map(ScheduledTask::getTask)
                .filter(task -> MESSAGE_REPORT_CLEANUP.equals(task.getRunnable().toString()))
                .findFirst().orElseThrow()
                .getRunnable().run();

        assertThat(readWriteTransaction).isTrue();
    }

    private Long notify(Member recipient, Post post, Member actor) {
        Comment comment = commentRepository.save(new Comment(post, "댓글", actor));
        return notificationRepository.save(new Notification(recipient, NotificationType.COMMENT, comment)).getId();
    }
}
