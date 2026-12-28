package org.board.member.service;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.global.exception.MemberSuspendedException;
import org.board.member.domain.Member;
import org.board.member.domain.MemberToken;
import org.board.member.domain.MemberTokenType;
import org.board.member.domain.SocialAccount;
import org.board.member.domain.SocialProvider;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.SocialAccountResponse;
import org.board.member.repository.MemberRepository;
import org.board.member.repository.MemberTokenRepository;
import org.board.member.repository.SocialAccountRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 소셜 계정의 가입·연결·해제(docs/56). 제공자와의 통신과 ID 토큰 검증은 Spring Security가 하고, 여기서는 검증된 값만 받는다.
 * 잠금은 회원 → 토큰·소셜 계정 순서다.
 */
@Service
@Transactional(readOnly = true)
public class SocialAccountService {

    private static final MemberTokenType LINK = MemberTokenType.SOCIAL_LINK;

    private final MemberRepository memberRepository;
    private final SocialAccountRepository socialAccountRepository;
    private final MemberTokenRepository memberTokenRepository;
    private final MemberService memberService;
    private final EmailVerificationService emailVerificationService;
    private final PasswordEncoder passwordEncoder;
    private final SecurityEventLogger securityEventLogger;
    private final Duration linkTtl;

    public SocialAccountService(MemberRepository memberRepository, SocialAccountRepository socialAccountRepository,
                                MemberTokenRepository memberTokenRepository, MemberService memberService,
                                EmailVerificationService emailVerificationService, PasswordEncoder passwordEncoder,
                                SecurityEventLogger securityEventLogger,
                                @Value("${board.social-login.link-ttl}") Duration linkTtl) {
        this.memberRepository = memberRepository;
        this.socialAccountRepository = socialAccountRepository;
        this.memberTokenRepository = memberTokenRepository;
        this.memberService = memberService;
        this.emailVerificationService = emailVerificationService;
        this.passwordEncoder = passwordEncoder;
        this.securityEventLogger = securityEventLogger;
        this.linkTtl = linkTtl;
    }

    /** 연결 주소에 넣을 값과 그 브라우저의 쿠키에만 둘 값. */
    public record LinkTicket(String token, String browserSecret, Duration ttl) {
    }

    public Optional<MemberResponse> findLinkedMember(SocialProfile profile) {
        return socialAccountRepository.findWithMember(profile.provider(), profile.subject())
                .map(SocialAccount::getMember)
                .map(MemberResponse::from);
    }

    /** 콜백에서 닉네임을 묻기 전에, 가입할 수 없는 계정을 미리 돌려보낸다. 가입할 때 다시 확인한다. */
    public void checkCanSignUp(SocialProfile profile) {
        if (profile.email() == null) {
            throw new SocialLoginException(SocialLoginError.EMAIL_MISSING);
        }
        if (memberRepository.existsByEmail(profile.email())) { // 자동으로 연결하지 않는다
            throw new SocialLoginException(SocialLoginError.EMAIL_REGISTERED);
        }
        try {
            MemberService.checkNotWithdrawnWhileSuspended(memberRepository, profile.email(), ErrorCode.SIGN_UP_SUSPENDED);
        } catch (MemberSuspendedException e) {
            throw new SocialLoginException(SocialLoginError.SIGN_UP_SUSPENDED);
        }
    }

    /**
     * 회원과 연결을 함께 만든다. 비밀번호에는 아무도 모르는 값을 넣는다(탈퇴와 같음).
     * 같은 소셜 계정의 가입이 겹쳐 unique 제약에 걸리면 409를 던진다. 부르는 쪽({@link SocialLoginService#signUp})이
     * 먼저 끝난 가입을 찾아 로그인시킨다.
     */
    @Transactional
    public MemberResponse signUp(SocialProfile profile, String nickname) {
        if (memberRepository.existsByEmail(profile.email())) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        MemberService.checkNotWithdrawnWhileSuspended(memberRepository, profile.email(), ErrorCode.SIGN_UP_SUSPENDED);
        Member member = Member.withoutPassword(profile.email(),
                passwordEncoder.encode(UUID.randomUUID().toString()), nickname);
        if (profile.emailVerified()) {
            member.verifyEmail(Instant.now());
        }
        try {
            memberRepository.saveAndFlush(member);
            socialAccountRepository.saveAndFlush(new SocialAccount(member, profile.provider(), profile.subject()));
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        if (profile.emailVerified()) {
            securityEventLogger.emailVerified(member.getId());
        } else {
            emailVerificationService.sendOnSignUp(member); // 메일은 커밋 뒤에 나간다(docs/29)
        }
        return MemberResponse.from(member);
    }

    public List<SocialAccountResponse> findAll(String email) {
        return socialAccountRepository.findByMemberEmail(email).stream().map(SocialAccountResponse::from).toList();
    }

    /**
     * 현재 비밀번호를 확인하고 한 번만 쓰는 연결 주소의 토큰을 만든다. 페이지 이동에는 JWT를 실을 수 없어 이 토큰이 회원을 가리킨다.
     * 주소를 남에게 열게 해 그 사람의 소셜 계정을 내 회원에 연결하지 못하도록, 해시에 이 브라우저의 쿠키 값을 섞는다.
     */
    @Transactional
    public LinkTicket requestLink(String email, SocialProvider provider, String password) {
        Member member = getMemberForUpdate(email);
        memberService.checkCurrentPassword(member, password);
        if (socialAccountRepository.existsByMemberIdAndProvider(member.getId(), provider)) {
            throw new BusinessException(ErrorCode.SOCIAL_ACCOUNT_ALREADY_LINKED);
        }
        memberTokenRepository.deleteByMemberIdAndType(member.getId(), LINK);
        String token = MemberMails.newToken();
        String browserSecret = MemberMails.newToken();
        memberTokenRepository.save(new MemberToken(member, LINK, linkHash(token, browserSecret),
                Instant.now().plus(linkTtl)));
        return new LinkTicket(token, browserSecret, linkTtl);
    }

    /** 연결 주소를 열었을 때 토큰을 사용 처리한다(28의 재설정 확인과 같은 순서). 쓸 수 없으면 비어 있다. */
    @Transactional
    public Optional<SocialLinkStart> startLink(String token, String browserSecret) {
        String tokenHash = linkHash(token, browserSecret);
        Instant now = Instant.now();
        return memberTokenRepository.findMemberIdByTokenHashAndType(tokenHash, LINK)
                .flatMap(memberRepository::findByIdForUpdate)
                .filter(member -> !member.isWithdrawn())
                .flatMap(member -> memberTokenRepository.findByTokenHashAndType(tokenHash, LINK)
                        .filter(t -> t.isUsable(now))
                        .map(t -> {
                            t.use(now);
                            return new SocialLinkStart(member.getId(), now);
                        }));
    }

    /**
     * 제공자에서 돌아온 뒤 연결한다. 제공자 화면에 있는 동안 비밀번호를 바꾸거나 재설정했으면(credentialsChangedAt)
     * 그 전에 비밀번호를 알던 사람의 요청일 수 있어 거절한다.
     */
    @Transactional
    public void link(SocialLinkStart start, SocialProfile profile) {
        Member member = memberRepository.findByIdForUpdate(start.memberId())
                .filter(m -> !m.isWithdrawn() && !m.getCredentialsChangedAt().isAfter(start.startedAt()))
                .orElseThrow(() -> new SocialLoginException(SocialLoginError.LINK_EXPIRED));
        Optional<SocialAccount> linked =
                socialAccountRepository.findWithMember(profile.provider(), profile.subject());
        if (linked.isPresent()) {
            if (linked.get().getMember().getId().equals(member.getId())) {
                return; // 이미 이 회원에 연결된 같은 계정
            }
            throw new SocialLoginException(SocialLoginError.ACCOUNT_IN_USE);
        }
        if (socialAccountRepository.existsByMemberIdAndProvider(member.getId(), profile.provider())) {
            throw new SocialLoginException(SocialLoginError.ALREADY_LINKED);
        }
        try {
            socialAccountRepository.saveAndFlush(new SocialAccount(member, profile.provider(), profile.subject()));
        } catch (DataIntegrityViolationException e) { // 같은 소셜 계정을 다른 회원이 동시에 연결하거나 그 계정으로 가입함
            throw new SocialLoginException(SocialLoginError.ACCOUNT_IN_USE);
        }
        securityEventLogger.socialLinked(member.getId(), profile.provider());
    }

    /** 비밀번호를 정하지 않은 회원은 해제하면 로그인할 방법이 없어 409다. */
    @Transactional
    public void unlink(String email, SocialProvider provider) {
        Member member = getMemberForUpdate(email);
        if (!socialAccountRepository.existsByMemberIdAndProvider(member.getId(), provider)) {
            throw new BusinessException(ErrorCode.SOCIAL_ACCOUNT_NOT_LINKED);
        }
        if (!member.isPasswordSet()) {
            throw new BusinessException(ErrorCode.PASSWORD_NOT_SET);
        }
        socialAccountRepository.deleteByMemberIdAndProvider(member.getId(), provider);
        securityEventLogger.socialUnlinked(member.getId(), provider);
    }

    private Member getMemberForUpdate(String email) {
        return memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private static String linkHash(String token, String browserSecret) {
        return RefreshTokenService.hash(token + "." + browserSecret);
    }
}
