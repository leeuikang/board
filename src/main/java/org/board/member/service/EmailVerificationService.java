package org.board.member.service;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.MemberToken;
import org.board.member.domain.MemberTokenType;
import org.board.member.repository.MemberRepository;
import org.board.member.repository.MemberTokenRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;

/**
 * 이메일 인증(docs/29). 28의 일회용 토큰(`member_token`, 해시만 저장, 한 번만)과 메일 발송을 그대로 쓴다.
 * 만료·사용된 토큰은 28의 매일 정리 작업이 종류와 상관없이 지운다.
 */
@Service
@Transactional(readOnly = true)
public class EmailVerificationService {

    private static final MemberTokenType TYPE = MemberTokenType.EMAIL_VERIFICATION;

    private final MemberRepository memberRepository;
    private final MemberTokenRepository memberTokenRepository;
    private final EmailVerificationRateLimiter rateLimiter;
    private final SecurityEventLogger securityEventLogger;
    private final ApplicationEventPublisher eventPublisher;
    private final Duration tokenTtl;

    public EmailVerificationService(MemberRepository memberRepository, MemberTokenRepository memberTokenRepository,
                                    EmailVerificationRateLimiter rateLimiter, SecurityEventLogger securityEventLogger,
                                    ApplicationEventPublisher eventPublisher,
                                    @Value("${board.email-verification.token-ttl}") Duration tokenTtl) {
        this.memberRepository = memberRepository;
        this.memberTokenRepository = memberTokenRepository;
        this.rateLimiter = rateLimiter;
        this.securityEventLogger = securityEventLogger;
        this.eventPublisher = eventPublisher;
        this.tokenTtl = tokenTtl;
    }

    /** 가입 트랜잭션 안에서 부른다. 이 발송도 다시 받기 제한의 첫 번째로 센다. */
    @Transactional
    public void sendOnSignUp(Member member) {
        issueToken(member);
    }

    /** 다시 받기. 이미 인증했으면 메일 없이 끝난다(204). 회원을 잠그고(회원 → 토큰) 이전 토큰을 지운 뒤 새 토큰을 저장한다. */
    @Transactional
    public void resend(String email) {
        Member member = memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (member.isEmailVerified()) {
            return;
        }
        issueToken(member);
    }

    /**
     * 토큰으로 회원 id만 읽고, 회원을 잠근 뒤 토큰을 쓰기 잠금으로 다시 읽어 사용 처리한다(28의 재설정 확인과 같은 순서).
     * 탈퇴와 겹치면 차례로 처리되고, 탈퇴가 먼저 끝났으면 400이다.
     */
    @Transactional
    public void confirm(String rawToken) {
        String tokenHash = RefreshTokenService.hash(rawToken);
        Long memberId = memberTokenRepository.findMemberIdByTokenHashAndType(tokenHash, TYPE)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_EMAIL_VERIFICATION_TOKEN));
        Member member = memberRepository.findByIdForUpdate(memberId)
                .filter(m -> !m.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_EMAIL_VERIFICATION_TOKEN));
        Instant now = Instant.now();
        MemberToken token = memberTokenRepository.findByTokenHashAndType(tokenHash, TYPE)
                .filter(t -> t.isUsable(now))
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_EMAIL_VERIFICATION_TOKEN));
        token.use(now);
        if (!member.isEmailVerified()) { // 토큰 밖(DB 수정 등)에서 이미 인증됐으면 처음 시각을 그대로 둔다
            member.verifyEmail(now);
            securityEventLogger.emailVerified(member.getId());
        }
    }

    private void issueToken(Member member) {
        Long memberId = member.getId();
        Instant acquiredAt = rateLimiter.acquire(memberId);
        // DB 작업이 실패해 롤백되면 메일이 나가지 않으므로 센 발송도 되돌린다(28과 같음)
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    rateLimiter.release(memberId, acquiredAt);
                }
            }
        });
        memberTokenRepository.deleteByMemberIdAndType(memberId, TYPE);
        String token = PasswordResetService.newToken();
        memberTokenRepository.save(new MemberToken(member, TYPE, RefreshTokenService.hash(token),
                Instant.now().plus(tokenTtl)));
        eventPublisher.publishEvent(new EmailVerificationRequestedEvent(member.getEmail(), token));
    }
}
