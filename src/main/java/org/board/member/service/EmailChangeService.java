package org.board.member.service;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.MemberToken;
import org.board.member.domain.MemberTokenType;
import org.board.member.repository.MemberRepository;
import org.board.member.repository.MemberTokenRepository;
import org.board.member.repository.RefreshTokenRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;

/**
 * 이메일 변경(docs/32). 요청의 확인(비밀번호·새 이메일)은 {@link MemberService#requestEmailChange}가 하고 여기서 링크를 보낸다.
 * 28·29의 일회용 토큰(`member_token`)을 쓰고, 바꿀 이메일은 토큰 행에 함께 둔다. 만료·사용된 토큰은 28의 매일 정리가 지운다.
 */
@Service
@Transactional(readOnly = true)
public class EmailChangeService {

    private static final MemberTokenType TYPE = MemberTokenType.EMAIL_CHANGE;

    private final MemberRepository memberRepository;
    private final MemberTokenRepository memberTokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final EmailChangeRateLimiter rateLimiter;
    private final SecurityEventLogger securityEventLogger;
    private final ApplicationEventPublisher eventPublisher;
    private final Duration tokenTtl;

    public EmailChangeService(MemberRepository memberRepository, MemberTokenRepository memberTokenRepository,
                              RefreshTokenRepository refreshTokenRepository, EmailChangeRateLimiter rateLimiter,
                              SecurityEventLogger securityEventLogger, ApplicationEventPublisher eventPublisher,
                              @Value("${board.email-change.token-ttl}") Duration tokenTtl) {
        this.memberRepository = memberRepository;
        this.memberTokenRepository = memberTokenRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.rateLimiter = rateLimiter;
        this.securityEventLogger = securityEventLogger;
        this.eventPublisher = eventPublisher;
        this.tokenTtl = tokenTtl;
    }

    /**
     * 잠근 회원의 이전 변경 토큰을 지우고(회원 → 토큰, 28·29와 같음) 새 토큰을 저장한다. 메일은 커밋 뒤 새 이메일로 간다.
     * 요청 제한을 넘으면 429이고, 롤백되면 센 요청을 되돌린다(29와 같음).
     */
    @Transactional
    public void sendLink(Member member, String newEmail) {
        Long memberId = member.getId();
        Instant acquiredAt = rateLimiter.acquire(memberId);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    rateLimiter.release(memberId, acquiredAt);
                }
            }
        });
        memberTokenRepository.deleteByMemberIdAndType(memberId, TYPE);
        String token = MemberMails.newToken();
        memberTokenRepository.save(new MemberToken(member, RefreshTokenService.hash(token),
                Instant.now().plus(tokenTtl), newEmail));
        securityEventLogger.emailChangeRequested(memberId);
        eventPublisher.publishEvent(new EmailChangeRequestedEvent(newEmail, token));
    }

    /**
     * 대기 중인 변경 링크를 무효로 한다. 비밀번호를 바꾸거나 재설정할 때, 회원을 잠근 뒤(회원 → 토큰) 부른다.
     * 비밀번호를 알아낸 사람이 요청해 둔 링크가 주인이 비밀번호를 바꾼 뒤에도 쓰이지 않게 한다(docs/32 리뷰 후).
     */
    @Transactional
    public void cancelPendingLinks(Long memberId) {
        memberTokenRepository.deleteByMemberIdAndType(memberId, TYPE);
    }

    /**
     * 토큰으로 회원 id만 읽고, 회원을 잠근 뒤 토큰을 쓰기 잠금으로 다시 읽어 사용 처리한다(28의 재설정과 같은 순서).
     * 같은 토큰이 동시에 와도 한 번만 바뀐다. 탈퇴가 먼저 끝났으면 400이다.
     * 바꾸면 이메일이 인증되고 이전 로그인(세션·액세스·리프레시 토큰)은 모두 끊기며, 이전 이메일로 알림이 간다.
     */
    @Transactional
    public void confirm(String rawToken) {
        String tokenHash = RefreshTokenService.hash(rawToken);
        Long memberId = memberTokenRepository.findMemberIdByTokenHashAndType(tokenHash, TYPE)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_EMAIL_CHANGE_TOKEN));
        Member member = memberRepository.findByIdForUpdate(memberId)
                .filter(m -> !m.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_EMAIL_CHANGE_TOKEN));
        Instant now = Instant.now();
        MemberToken token = memberTokenRepository.findByTokenHashAndType(tokenHash, TYPE)
                .filter(t -> t.isUsable(now))
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_EMAIL_CHANGE_TOKEN));
        member.checkCanWrite(); // 요청 뒤 정지됐으면 403. 롤백되므로 토큰은 남는다
        String newEmail = token.getNewEmail();
        // 요청과 확인 사이에 그 이메일로 가입했으면 409. 롤백되므로 토큰은 사용 처리되지 않고 남는다
        if (memberRepository.existsByEmail(newEmail)) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        // 요청 뒤에 그 이메일로 가입해 정지 중에 탈퇴했으면 요청 때처럼 403. 롤백되므로 토큰은 남는다(docs/21·32)
        MemberService.checkNotWithdrawnWhileSuspended(memberRepository, newEmail, ErrorCode.EMAIL_CHANGE_SUSPENDED);
        String oldEmail = member.getEmail();
        boolean oldEmailVerified = member.isEmailVerified();
        token.use(now);
        member.changeEmail(newEmail, now);
        try {
            memberRepository.flush();
        } catch (DataIntegrityViolationException e) { // 확인 직후 같은 이메일로 가입·변경이 겹쳐 unique 제약에 걸린 경우
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        refreshTokenRepository.revokeAllByMemberId(member.getId(), now);
        // 이전 이메일로 간 재설정 링크가 남아 있으면 이전 메일함을 가진 사람이 비밀번호를 바꿀 수 있으므로 지운다(회원 → 토큰)
        memberTokenRepository.deleteByMemberIdAndType(member.getId(), MemberTokenType.PASSWORD_RESET);
        memberTokenRepository.deleteByMemberIdAndType(member.getId(), MemberTokenType.SOCIAL_LINK); // 소셜 계정 연결 주소도(docs/56)
        securityEventLogger.emailChanged(member.getId());
        if (oldEmailVerified) { // 인증한 적 없는 이전 이메일은 주인이 확인되지 않아 알림을 보내지 않는다
            eventPublisher.publishEvent(new EmailChangedEvent(oldEmail));
        }
    }
}
