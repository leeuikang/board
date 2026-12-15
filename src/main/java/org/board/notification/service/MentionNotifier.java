package org.board.notification.service;

import org.board.comment.domain.Comment;
import org.board.member.domain.Member;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberRepository;
import org.board.notification.domain.Notification;
import org.board.notification.domain.NotificationType;
import org.board.notification.repository.NotificationRepository;
import org.board.notification.repository.NotificationSettingRepository;
import org.board.post.domain.Post;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 멘션 알림(docs/38). 글·댓글 작성과 같은 트랜잭션에서 부른다. 받는 회원은 잠그지 않고, 탈퇴·차단 여부도 잠그지 않고 읽는다(22·30과 같음).
 * 멘션 수와 무관하게 회원 조회 한 번, 차단 확인 한 번, 알림 설정 확인 한 번(docs/39)이다. 설정도 잠그지 않고 읽는다.
 */
@Component
public class MentionNotifier {

    private final MemberRepository memberRepository;
    private final MemberBlockRepository memberBlockRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationSettingRepository notificationSettingRepository;

    public MentionNotifier(MemberRepository memberRepository, MemberBlockRepository memberBlockRepository,
                           NotificationRepository notificationRepository,
                           NotificationSettingRepository notificationSettingRepository) {
        this.memberRepository = memberRepository;
        this.memberBlockRepository = memberBlockRepository;
        this.notificationRepository = notificationRepository;
        this.notificationSettingRepository = notificationSettingRepository;
    }

    public void notifyFromPost(Post post, List<Long> mentionIds) {
        for (Member recipient : recipients(post.getMember(), mentionIds, null)) {
            notificationRepository.save(new Notification(recipient, post));
        }
    }

    /** 같은 댓글로 이미 댓글·답글 알림을 받는 회원(alreadyNotifiedId)에게는 보내지 않는다. 한 행동에 알림 하나다. */
    public void notifyFromComment(Comment comment, List<Long> mentionIds, Long alreadyNotifiedId) {
        for (Member recipient : recipients(comment.getMember(), mentionIds, alreadyNotifiedId)) {
            notificationRepository.save(new Notification(recipient, NotificationType.MENTION, comment));
        }
    }

    /** 자기 자신·제외할 회원·없는 회원·탈퇴한 회원·쓴 사람을 차단한 회원·멘션 알림을 끈 회원을 뺀다. 같은 id는 한 번만. */
    private List<Member> recipients(Member actor, List<Long> mentionIds, Long excludedId) {
        if (mentionIds == null || mentionIds.isEmpty()) {
            return List.of();
        }
        Set<Long> ids = new LinkedHashSet<>(mentionIds);
        ids.remove(actor.getId());
        ids.remove(excludedId);
        if (ids.isEmpty()) {
            return List.of();
        }
        Set<Long> excluded = new HashSet<>(memberBlockRepository.findBlockerIdsAmong(actor.getId(), ids));
        excluded.addAll(notificationSettingRepository.findMemberIdsDisabledAmong(NotificationType.MENTION, ids));
        return memberRepository.findAllById(ids).stream()
                .filter(m -> !m.isWithdrawn() && !excluded.contains(m.getId()))
                .toList();
    }
}
