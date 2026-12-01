package org.board.global.config;

import org.board.board.repository.BoardRepository;
import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.notification.domain.Notification;
import org.board.notification.domain.NotificationType;
import org.board.notification.repository.NotificationRepository;
import org.board.notification.service.NotificationService;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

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
    @Autowired
    NotificationRepository notificationRepository;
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
    public static final String REFRESH_TOKEN_CLEANUP = "org.board.member.service.RefreshTokenService.deleteExpired";

    @Test
    void 세션_모드에서도_알림_정리가_설정한_시각으로_등록되고_리프레시_토큰_정리는_없다() {
        assertThat(cronTasks(scheduledTaskHolder))
                .containsEntry(NOTIFICATION_CLEANUP, "0 15 2 * * *")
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

    private Long notify(Member recipient, Post post, Member actor) {
        Comment comment = commentRepository.save(new Comment(post, "댓글", actor));
        return notificationRepository.save(new Notification(recipient, NotificationType.COMMENT, comment)).getId();
    }
}
