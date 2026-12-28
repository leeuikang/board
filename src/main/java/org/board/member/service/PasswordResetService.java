package org.board.member.service;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.MemberToken;
import org.board.member.domain.MemberTokenType;
import org.board.member.dto.PasswordResetConfirmRequest;
import org.board.member.repository.MemberRepository;
import org.board.member.repository.MemberTokenRepository;
import org.board.member.repository.RefreshTokenRepository;
import org.board.member.repository.SocialAccountRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

/**
 * 메일 링크로 비밀번호 재설정(docs/28). 가입 여부를 드러내지 않도록 요청은 늘 성공(204)처럼 보이고, 가입된 회원에게만 메일을 보낸다.
 * 토큰 원문은 메일에만 있고 DB에는 SHA-256 해시만 둔다(리프레시 토큰과 같음).
 */
@Service
@Transactional(readOnly = true)
public class PasswordResetService {

    private static final int BCRYPT_MAX_BYTES = 72;
    private static final MemberTokenType TYPE = MemberTokenType.PASSWORD_RESET;

    private final MemberRepository memberRepository;
    private final MemberTokenRepository memberTokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final SocialAccountRepository socialAccountRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptService loginAttemptService;
    private final PasswordResetRateLimiter rateLimiter;
    private final SecurityEventLogger securityEventLogger;
    private final ApplicationEventPublisher eventPublisher;
    private final Duration tokenTtl;

    public PasswordResetService(MemberRepository memberRepository, MemberTokenRepository memberTokenRepository,
                                RefreshTokenRepository refreshTokenRepository,
                                SocialAccountRepository socialAccountRepository, PasswordEncoder passwordEncoder,
                                LoginAttemptService loginAttemptService, PasswordResetRateLimiter rateLimiter,
                                SecurityEventLogger securityEventLogger, ApplicationEventPublisher eventPublisher,
                                @Value("${board.password-reset.token-ttl}") Duration tokenTtl) {
        this.memberRepository = memberRepository;
        this.memberTokenRepository = memberTokenRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.socialAccountRepository = socialAccountRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginAttemptService = loginAttemptService;
        this.rateLimiter = rateLimiter;
        this.securityEventLogger = securityEventLogger;
        this.eventPublisher = eventPublisher;
        this.tokenTtl = tokenTtl;
    }

    /**
     * 요청 제한은 가입 여부와 상관없이 센다. 가입된 회원이면 회원을 잠근 뒤(회원 → 토큰 순서) 이전 토큰을 지우고 새 토큰을 저장한다.
     * 메일은 커밋 뒤 별도 스레드에서 보낸다({@link PasswordResetMailSender}). 탈퇴한 회원은 이메일이 바뀌어 찾을 수 없다.
     */
    @Transactional
    public void requestReset(String rawEmail) {
        String email = Member.normalizeEmail(rawEmail);
        Instant acquiredAt = rateLimiter.acquire(email);
        // DB 작업이 실패해 롤백되면 메일이 나가지 않으므로 센 요청도 되돌린다(다시 요청할 때 429가 되지 않게)
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    rateLimiter.release(email, acquiredAt);
                }
            }
        });
        memberRepository.findByEmailForUpdate(email).ifPresent(member -> {
            memberTokenRepository.deleteByMemberIdAndType(member.getId(), TYPE);
            String token = MemberMails.newToken();
            memberTokenRepository.save(new MemberToken(member, TYPE, RefreshTokenService.hash(token),
                    Instant.now().plus(tokenTtl)));
            securityEventLogger.passwordResetRequested(member.getId());
            eventPublisher.publishEvent(new PasswordResetRequestedEvent(member.getEmail(), token));
        });
    }

    /**
     * 토큰으로 회원을 찾고, 회원을 잠근 뒤 토큰을 다시 읽어 사용 처리한다. 같은 토큰이 동시에 와도 잠금을 늦게 얻은 쪽은
     * 사용된 토큰을 보아 400이다. 바꾼 뒤는 08의 비밀번호 변경과 같다: 이전 세션·토큰 무효화, 리프레시 토큰 폐기.
     * 로그인 실패 횟수(09)도 지운다. 정지된 회원도 바꿀 수 있다(정지는 쓰기 금지).
     * 아직 이메일을 인증하지 않았으면 인증도 된다(docs/29).
     */
    @Transactional
    public void confirm(PasswordResetConfirmRequest request) {
        if (request.newPassword().getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new BusinessException(ErrorCode.NEW_PASSWORD_TOO_LONG);
        }
        String tokenHash = RefreshTokenService.hash(request.token());
        Long memberId = memberTokenRepository.findMemberIdByTokenHashAndType(tokenHash, TYPE)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_PASSWORD_RESET_TOKEN));
        Member member = memberRepository.findByIdForUpdate(memberId)
                .filter(m -> !m.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_PASSWORD_RESET_TOKEN));
        Instant now = Instant.now();
        // 잠금을 기다리는 사이 다른 요청이 쓰거나 새 요청으로 지워졌을 수 있어 다시 읽는다
        MemberToken token = memberTokenRepository.findByTokenHashAndType(tokenHash, TYPE)
                .filter(t -> t.isUsable(now))
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_PASSWORD_RESET_TOKEN));
        token.use(now);
        member.changePassword(passwordEncoder.encode(request.newPassword()));
        refreshTokenRepository.revokeAllByMemberId(member.getId(), now);
        // 요청해 둔 이메일 변경 링크도 무효(docs/32). 비밀번호를 빼앗긴 뒤 되찾는 경로이므로 특히 필요하다
        memberTokenRepository.deleteByMemberIdAndType(member.getId(), MemberTokenType.EMAIL_CHANGE);
        // 남이 연결해 둔 소셜 계정으로 계속 로그인하지 못하게 연결도 모두 끊는다(docs/56). 주인은 다시 연결한다
        memberTokenRepository.deleteByMemberIdAndType(member.getId(), MemberTokenType.SOCIAL_LINK);
        socialAccountRepository.deleteByMemberId(member.getId());
        loginAttemptService.reset(member.getEmail());
        securityEventLogger.passwordReset(member.getId());
        if (!member.isEmailVerified()) { // 메일 링크를 열었으니 메일함을 가진 것이 확인됐다(docs/29)
            member.verifyEmail(now);
            securityEventLogger.emailVerified(member.getId());
        }
    }

    /** 만료됐거나 이미 쓴 토큰은 다시 쓸 수 없으므로 매일 지운다(25의 예약 작업 설정). */
    @Scheduled(cron = "${board.member-token.cleanup-cron}")
    @Transactional
    public void deleteUnusableTokens() {
        memberTokenRepository.deleteUnusable(Instant.now());
    }
}
