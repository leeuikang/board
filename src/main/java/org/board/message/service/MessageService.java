package org.board.message.service;

import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberRepository;
import org.board.member.service.WriteRateLimiter;
import org.board.message.domain.Message;
import org.board.message.dto.MessageResponse;
import org.board.message.dto.MessageSendRequest;
import org.board.message.repository.MessageRepository;
import org.board.notification.dto.UnreadCountResponse;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** 쪽지(docs/55). 남의 쪽지는 관리자에게도 없는 쪽지처럼 404다. */
@Service
@Transactional(readOnly = true)
public class MessageService {

    private final MessageRepository messageRepository;
    private final MemberRepository memberRepository;
    private final MemberBlockRepository memberBlockRepository;
    private final WriteRateLimiter writeRateLimiter;

    public MessageService(MessageRepository messageRepository, MemberRepository memberRepository,
                          MemberBlockRepository memberBlockRepository, WriteRateLimiter writeRateLimiter) {
        this.messageRepository = messageRepository;
        this.memberRepository = memberRepository;
        this.memberBlockRepository = memberBlockRepository;
        this.writeRateLimiter = writeRateLimiter;
    }

    /**
     * 보내는 회원만 잠근다. 받는 회원은 잠그지 않고 탈퇴·차단 여부를 읽는다(docs/00).
     * 받는 회원이 나를 차단했으면 상대가 이미 지운 쪽지로 저장해, 내게는 보통 쪽지처럼 보이고 상대에게는 나오지 않는다.
     * 차단 사실이 드러나지 않도록 응답과 한도 계산도 같게 한다.
     */
    @Transactional
    public MessageResponse send(String email, MessageSendRequest request) {
        Member sender = memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        sender.checkCanWrite(); // 정지 중이면 403(docs/21)
        sender.checkEmailVerified(); // 미인증이면 403(docs/29)
        if (sender.getId().equals(request.recipientId())) {
            throw new BusinessException(ErrorCode.CANNOT_MESSAGE_SELF);
        }
        writeRateLimiter.checkAllowed(WriteRateLimiter.Target.MESSAGE, sender);
        Member recipient = memberRepository.findById(request.recipientId())
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (recipient.isWithdrawn()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
        if (memberBlockRepository.existsByBlockerIdAndBlockedId(sender.getId(), recipient.getId())) {
            throw new BusinessException(ErrorCode.CANNOT_MESSAGE_BLOCKED);
        }
        Message message = new Message(sender, recipient, request.content());
        if (memberBlockRepository.existsByBlockerIdAndBlockedId(recipient.getId(), sender.getId())) {
            message.deleteFromReceivedBox(LocalDateTime.now());
        }
        messageRepository.save(message);
        writeRateLimiter.record(WriteRateLimiter.Target.MESSAGE, sender);
        return MessageResponse.sent(message);
    }

    /** 최신순. */
    public PageResponse<MessageResponse> findReceived(String email, int page, int size) {
        return PageResponse.from(messageRepository
                .findByRecipientIdAndRecipientDeletedAtIsNull(getMember(email).getId(), latest(page, size))
                .map(MessageResponse::received));
    }

    /** 최신순. */
    public PageResponse<MessageResponse> findSent(String email, int page, int size) {
        return PageResponse.from(messageRepository
                .findBySenderIdAndSenderDeletedAtIsNull(getMember(email).getId(), latest(page, size))
                .map(MessageResponse::sent));
    }

    public UnreadCountResponse countUnread(String email) {
        return new UnreadCountResponse(messageRepository
                .countByRecipientIdAndRecipientDeletedAtIsNullAndReadAtIsNull(getMember(email).getId()));
    }

    /** 받은 회원만 할 수 있다. 이미 읽었으면 아무 일도 하지 않는다. */
    @Transactional
    public void read(String email, Long id) {
        Long memberId = getMember(email).getId();
        Message message = getMessageForUpdate(id);
        if (!message.isInReceivedBoxOf(memberId)) {
            throw new BusinessException(ErrorCode.MESSAGE_NOT_FOUND);
        }
        message.read(LocalDateTime.now());
    }

    /** 내 쪽지함에서만 지운다. 상대도 이미 지웠으면 행을 지운다. */
    @Transactional
    public void delete(String email, Long id) {
        Long memberId = getMember(email).getId();
        Message message = getMessageForUpdate(id);
        if (message.isInSentBoxOf(memberId)) {
            message.deleteFromSentBox(LocalDateTime.now());
        } else if (message.isInReceivedBoxOf(memberId)) {
            message.deleteFromReceivedBox(LocalDateTime.now());
        } else {
            throw new BusinessException(ErrorCode.MESSAGE_NOT_FOUND);
        }
        if (message.isDeletedByBoth()) {
            messageRepository.delete(message);
        }
    }

    private static PageRequest latest(int page, int size) {
        return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
    }

    private Message getMessageForUpdate(Long id) {
        return messageRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.MESSAGE_NOT_FOUND));
    }

    private Member getMember(String email) {
        return memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }
}
