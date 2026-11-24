package org.board.member.service;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.RefreshToken;
import org.board.member.repository.MemberRepository;
import org.board.member.repository.RefreshTokenRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * JWT 모드의 리프레시 토큰 발급·회전·폐기(docs/12). JWT 모드에서만 등록된다({@code JwtAuthConfig}).
 * 원문은 클라이언트에만 있고 DB에는 SHA-256 해시만 둔다.
 */
@Transactional(readOnly = true)
public class RefreshTokenService {

    private static final int TOKEN_BYTES = 32;

    private final RefreshTokenRepository refreshTokenRepository;
    private final MemberRepository memberRepository;
    private final SecurityEventLogger securityEventLogger;
    private final Duration expiration;
    private final Duration reuseGrace;
    private final SecureRandom secureRandom = new SecureRandom();

    public RefreshTokenService(RefreshTokenRepository refreshTokenRepository, MemberRepository memberRepository,
                               SecurityEventLogger securityEventLogger, Duration expiration, Duration reuseGrace) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.memberRepository = memberRepository;
        this.securityEventLogger = securityEventLogger;
        this.expiration = expiration;
        this.reuseGrace = reuseGrace;
    }

    public record Rotation(String email, String refreshToken) {
    }

    public Duration getExpiration() {
        return expiration;
    }

    /** 로그인 직후 새 묶음(family)의 첫 토큰을 만든다. */
    @Transactional
    public String issue(String email) {
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        return save(member, UUID.randomUUID().toString(), Instant.now());
    }

    /**
     * 쓴 토큰을 폐기하고 같은 묶음의 새 토큰을 준다. 회원을 먼저 잠가(회원 → 토큰 순서) 비밀번호 변경·탈퇴와 차례로 처리한다.
     * 폐기된 지 유예 시간이 지난 토큰이 오면 재사용(탈취)으로 보고 묶음 전체를 폐기한다. 이 폐기는 401을 던져도 남아야 하므로
     * {@link BusinessException}으로는 롤백하지 않는다(이 메서드의 다른 실패 경로는 아무것도 바꾸지 않는다).
     * 유예 시간 안이면 동시 재발급(여러 탭이 같은 쿠키로 동시에 요청 등)에서 늦은 쪽으로 보고 401만 준다.
     * 늦은 요청이 앞선 요청의 커밋 뒤에 토큰을 읽으면 읽은 시점으로는 재사용과 구별할 수 없어 시간으로 구별한다.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public Rotation rotate(String rawToken) {
        String tokenHash = hash(rawToken);
        RefreshToken token = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        Member member = memberRepository.findByIdForUpdate(token.getMember().getId())
                .filter(m -> !m.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        Instant now = Instant.now();
        if (token.isRevoked()) {
            if (token.isRevokedAtOrBefore(now.minus(reuseGrace))) {
                refreshTokenRepository.revokeFamily(token.getFamilyId(), now);
                securityEventLogger.refreshTokenReused(member.getId());
            }
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        // 일괄 갱신은 영속성 컨텍스트를 거치지 않아 token의 revokedAt은 갱신 뒤에도 null로 남는다. 이후 token의 폐기 여부를 읽지 않는다.
        if (token.isExpired(now) || refreshTokenRepository.revokeByTokenHash(tokenHash, now) == 0) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        return new Rotation(member.getEmail(), save(member, token.getFamilyId(), now));
    }

    /**
     * 로그아웃. 그 토큰이 속한 묶음(같은 로그인)을 모두 폐기한다. 그 토큰 하나만 폐기하면, 같은 쿠키로 진행 중이던 재발급이
     * 먼저 끝났을 때 새로 나간 토큰이 살아남는다. 없는 토큰이면 아무것도 하지 않는다.
     */
    @Transactional
    public void revoke(String rawToken) {
        refreshTokenRepository.findByTokenHash(hash(rawToken))
                .ifPresent(token -> refreshTokenRepository.revokeFamily(token.getFamilyId(), Instant.now()));
    }

    /** 만료된 토큰은 재발급에도 재사용 감지에도 쓰이지 않으므로 매일 지운다. */
    @Scheduled(cron = "0 0 4 * * *")
    @Transactional
    public void deleteExpired() {
        refreshTokenRepository.deleteExpired(Instant.now());
    }

    private String save(Member member, String familyId, Instant now) {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        refreshTokenRepository.save(new RefreshToken(member, hash(rawToken), familyId, now.plus(expiration)));
        return rawToken;
    }

    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // 모든 JVM은 SHA-256을 지원해야 한다
        }
    }
}
