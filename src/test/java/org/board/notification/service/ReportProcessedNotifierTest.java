package org.board.notification.service;

import jakarta.persistence.EntityManager;
import org.board.global.config.JpaAuditingConfig;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.notification.domain.Notification;
import org.board.notification.domain.NotificationSetting;
import org.board.notification.domain.NotificationType;
import org.board.notification.repository.NotificationRepository;
import org.board.notification.repository.NotificationSettingRepository;
import org.board.report.domain.ReportReason;
import org.board.report.domain.ReportTarget;
import org.board.report.repository.PendingReport;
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

/** 신고 처리 완료 알림(docs/45)을 누구에게 만드는지와 쿼리 수. 승인·기각 흐름은 ReportProcessedNotificationIntegrationTest가 본다. */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({ReportProcessedNotifier.class, JpaAuditingConfig.class})
class ReportProcessedNotifierTest {

    private static final LocalDateTime REPORTED_AT = LocalDateTime.of(2026, 12, 1, 9, 30);

    @Autowired
    ReportProcessedNotifier notifier;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    NotificationRepository notificationRepository;
    @Autowired
    NotificationSettingRepository notificationSettingRepository;
    @Autowired
    EntityManager entityManager;

    List<Member> reporters = new ArrayList<>();

    @BeforeEach
    void setUp() {
        for (int i = 0; i < 6; i++) {
            reporters.add(memberRepository.save(new Member("r" + i + "@processed.com", "encoded", "신고자" + i)));
        }
    }

    private PendingReport report(int i) {
        return new PendingReport(reporters.get(i).getId(), ReportReason.SPAM, REPORTED_AT);
    }

    private List<Notification> received(int i) {
        entityManager.flush();
        entityManager.clear();
        return entityManager.createQuery("select n from Notification n where n.recipient.id = :id and n.type = :type",
                        Notification.class)
                .setParameter("id", reporters.get(i).getId())
                .setParameter("type", NotificationType.REPORT_PROCESSED)
                .getResultList();
    }

    @Test
    void 신고_정보만_담고_글_댓글_처리한_관리자는_담지_않는다() {
        notifier.notifyProcessed(ReportTarget.COMMENT, List.of(report(0)));

        assertThat(received(0)).singleElement().satisfies(n -> {
            assertThat(n.getPost()).isNull();
            assertThat(n.getComment()).isNull();
            assertThat(n.getActor()).isNull();
            assertThat(n.getReportTarget()).isEqualTo(ReportTarget.COMMENT);
            assertThat(n.getReportReason()).isEqualTo(ReportReason.SPAM);
            assertThat(n.getReportedAt()).isEqualTo(REPORTED_AT);
            assertThat(n.isRead()).isFalse();
        });
    }

    @Test
    void 탈퇴한_회원과_이_종류를_끈_회원에게는_만들지_않는다() {
        reporters.get(1).withdraw("unusable");
        notificationSettingRepository.save(new NotificationSetting(reporters.get(2), NotificationType.REPORT_PROCESSED));
        notificationSettingRepository.save(new NotificationSetting(reporters.get(3), NotificationType.MENTION));

        notifier.notifyProcessed(ReportTarget.POST, List.of(report(0), report(1), report(2), report(3)));

        assertThat(received(0)).hasSize(1);
        assertThat(received(1)).isEmpty();
        assertThat(received(2)).isEmpty();
        assertThat(received(3)).as("다른 종류를 끈 것은 상관없다").hasSize(1);
    }

    @Test
    void 신고가_없으면_아무것도_읽거나_만들지_않는다() {
        assertThat(selectsOf(() -> notifier.notifyProcessed(ReportTarget.POST, List.of()))).isZero();
        assertThat(notificationRepository.count()).isZero();
    }

    @Test
    void 읽는_쿼리_수는_신고한_회원_수와_상관없다() {
        long one = selectsOf(() -> notifier.notifyProcessed(ReportTarget.POST, List.of(report(0))));
        long five = selectsOf(() -> notifier.notifyProcessed(ReportTarget.POST,
                List.of(report(1), report(2), report(3), report(4), report(5))));

        assertThat(five).isEqualTo(one);
        assertThat(notificationRepository.count()).isEqualTo(6);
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
