package org.board.notification.service;

import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.notification.dto.NotificationResponse;
import org.board.notification.dto.UnreadCountResponse;
import org.board.notification.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;

/** 알림 조회·읽음(docs/22)과 오래된 알림 정리(docs/25). 알림은 댓글 작성(CommentService)에서 만든다. */
@Service
@Transactional(readOnly = true)
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;
    private final MemberRepository memberRepository;
    private final Duration readRetention;

    public NotificationService(NotificationRepository notificationRepository, MemberRepository memberRepository,
                               @Value("${board.notification.read-retention}") Duration readRetention) {
        this.notificationRepository = notificationRepository;
        this.memberRepository = memberRepository;
        this.readRetention = readRetention;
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

    /** 매일 한 번, 읽은 지 보관 기간이 지난 알림을 지운다. 서버가 여러 대여도 지울 대상이 같아 결과가 같다. */
    @Scheduled(cron = "${board.notification.cleanup-cron}")
    @Transactional
    public void deleteOldRead() {
        deleteOldRead(LocalDateTime.now());
    }

    /** now 기준으로 보관 기간 전에 읽은 알림을 지운다. 안 읽은 알림은 남긴다. 글·회원은 잠그지 않는다. */
    @Transactional
    public int deleteOldRead(LocalDateTime now) {
        int deleted = notificationRepository.deleteReadBefore(now.minus(readRetention));
        if (deleted > 0) {
            log.info("읽은 지 {} 지난 알림 {}개를 지웠습니다.", readRetention, deleted);
        }
        return deleted;
    }

    private Member getMember(String email) {
        return memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }
}
