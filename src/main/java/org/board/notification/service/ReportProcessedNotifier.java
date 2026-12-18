package org.board.notification.service;

import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.notification.domain.Notification;
import org.board.notification.domain.NotificationType;
import org.board.notification.repository.NotificationRepository;
import org.board.notification.repository.NotificationSettingRepository;
import org.board.report.domain.ReportTarget;
import org.board.report.repository.PendingReport;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 신고 처리 완료 알림(docs/45). 승인·기각과 같은 트랜잭션에서, 처리하기 전에 읽어 둔 신고로 부른다.
 * 승인인지 기각인지, 어느 글·댓글인지, 누가 처리했는지는 담지 않는다. 받는 회원과 알림 설정은 잠그지 않고 읽는다(22·39).
 * 신고한 회원 수와 무관하게 회원 조회 한 번, 알림 설정 확인 한 번이다.
 */
@Component
public class ReportProcessedNotifier {

    private final MemberRepository memberRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationSettingRepository notificationSettingRepository;

    public ReportProcessedNotifier(MemberRepository memberRepository, NotificationRepository notificationRepository,
                                   NotificationSettingRepository notificationSettingRepository) {
        this.memberRepository = memberRepository;
        this.notificationRepository = notificationRepository;
        this.notificationSettingRepository = notificationSettingRepository;
    }

    /** 탈퇴한 회원과 이 종류를 끈 회원(docs/39)은 뺀다. 한 회원의 신고는 대상마다 하나뿐이다(docs/13·17). */
    public void notifyProcessed(ReportTarget target, List<PendingReport> reports) {
        if (reports.isEmpty()) {
            return;
        }
        Map<Long, PendingReport> byMember = reports.stream()
                .collect(Collectors.toMap(PendingReport::memberId, Function.identity()));
        Set<Long> disabled = new HashSet<>(notificationSettingRepository.findMemberIdsDisabledAmong(
                NotificationType.REPORT_PROCESSED, byMember.keySet()));
        List<Notification> notifications = memberRepository.findAllById(byMember.keySet()).stream()
                .filter(m -> !m.isWithdrawn() && !disabled.contains(m.getId()))
                .map(m -> notification(m, target, byMember.get(m.getId())))
                .toList();
        notificationRepository.saveAll(notifications);
    }

    private static Notification notification(Member recipient, ReportTarget target, PendingReport report) {
        return new Notification(recipient, target, report.reason(), report.reportedAt());
    }
}
