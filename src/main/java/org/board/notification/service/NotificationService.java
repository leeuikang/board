package org.board.notification.service;

import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.notification.dto.NotificationResponse;
import org.board.notification.dto.UnreadCountResponse;
import org.board.notification.repository.NotificationRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** 알림 조회·읽음(docs/22). 알림은 댓글 작성(CommentService)에서 만든다. */
@Service
@Transactional(readOnly = true)
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final MemberRepository memberRepository;

    public NotificationService(NotificationRepository notificationRepository, MemberRepository memberRepository) {
        this.notificationRepository = notificationRepository;
        this.memberRepository = memberRepository;
    }

    /** 최신순. */
    public PageResponse<NotificationResponse> findMine(String email, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return PageResponse.from(notificationRepository.findByRecipientId(getMember(email).getId(), pageable)
                .map(NotificationResponse::from));
    }

    public UnreadCountResponse countUnread(String email) {
        return new UnreadCountResponse(
                notificationRepository.countByRecipientIdAndReadAtIsNull(getMember(email).getId()));
    }

    /** 남의 알림도 없는 알림처럼 404다. 이미 읽은 알림이면 아무 일도 하지 않는다. */
    @Transactional
    public void read(String email, Long id) {
        if (notificationRepository.markRead(id, getMember(email).getId(), LocalDateTime.now()) == 0) {
            throw new BusinessException(ErrorCode.NOTIFICATION_NOT_FOUND);
        }
    }

    @Transactional
    public void readAll(String email) {
        notificationRepository.markAllRead(getMember(email).getId(), LocalDateTime.now());
    }

    private Member getMember(String email) {
        return memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }
}
