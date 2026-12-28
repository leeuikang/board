package org.board.member.service;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.MemberResponse;
import org.springframework.stereotype.Service;

import java.util.Optional;

/** 소셜 로그인과 가입(docs/56). 가입이 롤백된 뒤 다시 찾아야 하므로 이 클래스에는 트랜잭션을 두지 않는다. */
@Service
public class SocialLoginService {

    private final SocialAccountService socialAccountService;
    private final SecurityEventLogger securityEventLogger;

    public SocialLoginService(SocialAccountService socialAccountService, SecurityEventLogger securityEventLogger) {
        this.socialAccountService = socialAccountService;
        this.securityEventLogger = securityEventLogger;
    }

    /** 연결된 회원. 없으면 가입할 수 있는지 확인하고 빈 값을 돌려준다(닉네임을 받아 {@link #signUp}으로 마친다). */
    public Optional<MemberResponse> login(SocialProfile profile) {
        Optional<MemberResponse> member = socialAccountService.findLinkedMember(profile);
        if (member.isEmpty()) {
            socialAccountService.checkCanSignUp(profile);
        }
        member.ifPresent(m -> securityEventLogger.socialLoginSucceeded(m.id(), profile.provider()));
        return member;
    }

    /** 그 사이 같은 소셜 계정으로 가입됐으면(두 번 누름, 다른 탭) 새로 만들지 않고 그 회원으로 로그인한다. */
    public MemberResponse signUp(SocialProfile profile, String nickname) {
        MemberResponse member = socialAccountService.findLinkedMember(profile)
                .orElseGet(() -> signUpOrFindLinked(profile, nickname));
        securityEventLogger.socialLoginSucceeded(member.id(), profile.provider());
        return member;
    }

    private MemberResponse signUpOrFindLinked(SocialProfile profile, String nickname) {
        try {
            return socialAccountService.signUp(profile, nickname);
        } catch (BusinessException e) {
            if (e.getErrorCode() != ErrorCode.DUPLICATE_EMAIL) {
                throw e;
            }
            return socialAccountService.findLinkedMember(profile).orElseThrow(() -> e);
        }
    }
}
