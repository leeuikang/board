package org.board.global.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.board.member.controller.SessionLoginHandler;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * 회원이 아직 있고(탈퇴하지 않았고), 로그인한 시각이 그 회원의 {@code credentialsChangedAt}보다 이르지 않은지 본다.
 * 비밀번호를 바꿨거나 같은 이메일로 다시 가입했다면 그 전에 만든 세션·토큰은 무효다(docs/10).
 */
@Component
public class MemberLoginStateChecker implements LoginStateChecker {

    private final MemberRepository memberRepository;

    public MemberLoginStateChecker(MemberRepository memberRepository) {
        this.memberRepository = memberRepository;
    }

    @Override
    public boolean isValid(Authentication authentication, HttpServletRequest request) {
        return memberRepository.findByEmail(authentication.getName())
                .filter(member -> isLoggedInAfterCredentialsChange(authentication, request, member))
                .isPresent();
    }

    private static boolean isLoggedInAfterCredentialsChange(Authentication authentication, HttpServletRequest request,
                                                            Member member) {
        Instant changedAt = member.getCredentialsChangedAt().atZone(ZoneId.systemDefault()).toInstant();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            // iat는 초 단위로 잘려 담기므로 기준 시각도 초 단위로 자른다. 바꾼 그 초에 발급된 옛 토큰은 걸러지지 않는다.
            // 서버 한 대(같은 시계)와 초 미만까지 저장하는 시각 컬럼을 전제로 한다(docs/08 참고).
            Instant issuedAt = jwt.getToken().getIssuedAt();
            return issuedAt != null && !issuedAt.isBefore(changedAt.truncatedTo(ChronoUnit.SECONDS));
        }
        HttpSession session = request.getSession(false);
        Object loginAt = session == null ? null : session.getAttribute(SessionLoginHandler.LOGIN_AT);
        return loginAt instanceof Instant at && !at.isBefore(changedAt);
    }
}
