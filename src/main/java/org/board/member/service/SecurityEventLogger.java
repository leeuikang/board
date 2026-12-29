package org.board.member.service;

import jakarta.servlet.http.HttpServletRequest;
import org.board.member.domain.Role;
import org.board.member.domain.SocialProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;

/**
 * 보안 이벤트를 별도 로거({@code board.security})로 남긴다(docs/12).
 * 회원은 id로 남기고, 가입되지 않은 이메일만 마스킹해 남긴다. 비밀번호·토큰·세션 id는 받지도 않는다.
 */
@Component
public class SecurityEventLogger {

    private static final Logger log = LoggerFactory.getLogger("board.security");

    public void loginSucceeded(Long memberId) {
        log.info("event=LOGIN_SUCCESS memberId={} ip={}", memberId, clientIp());
    }

    /** memberId는 가입되지 않은 이메일이면 null이다. */
    public void loginFailed(Long memberId, String email) {
        log.warn("event=LOGIN_FAILURE {} ip={}", subject(memberId, email), clientIp());
    }

    public void loginBlocked(Long memberId, String email) {
        log.warn("event=LOGIN_BLOCKED {} ip={}", subject(memberId, email), clientIp());
    }

    public void passwordChanged(Long memberId) {
        log.info("event=PASSWORD_CHANGED memberId={} ip={}", memberId, clientIp());
    }

    /** 가입된 회원이 재설정 메일을 요청함(docs/28). 없는 이메일은 남기지 않는다(가입 여부를 남기지 않음). */
    public void passwordResetRequested(Long memberId) {
        log.info("event=PASSWORD_RESET_REQUESTED memberId={} ip={}", memberId, clientIp());
    }

    public void passwordReset(Long memberId) {
        log.info("event=PASSWORD_RESET memberId={} ip={}", memberId, clientIp());
    }

    public void emailVerified(Long memberId) {
        log.info("event=EMAIL_VERIFIED memberId={} ip={}", memberId, clientIp());
    }

    /** 이메일 변경 요청(docs/32). 이메일 원문은 남기지 않는다. */
    public void emailChangeRequested(Long memberId) {
        log.info("event=EMAIL_CHANGE_REQUESTED memberId={} ip={}", memberId, clientIp());
    }

    public void emailChanged(Long memberId) {
        log.info("event=EMAIL_CHANGED memberId={} ip={}", memberId, clientIp());
    }

    public void withdrawn(Long memberId) {
        log.info("event=WITHDRAWN memberId={} ip={}", memberId, clientIp());
    }

    public void refreshTokenReused(Long memberId) {
        log.warn("event=REFRESH_TOKEN_REUSE memberId={} ip={}", memberId, clientIp());
    }

    /** 관리자가 남의 글을 지움(docs/13). 지운 글의 내용은 남기지 않는다. */
    public void adminDeletedPost(Long adminId, Long postId) {
        log.info("event=ADMIN_DELETE_POST adminId={} postId={} ip={}", adminId, postId, clientIp());
    }

    public void postPinned(Long adminId, Long postId) {
        log.info("event=POST_PINNED adminId={} postId={} ip={}", adminId, postId, clientIp());
    }

    public void postUnpinned(Long adminId, Long postId) {
        log.info("event=POST_UNPINNED adminId={} postId={} ip={}", adminId, postId, clientIp());
    }

    public void adminDeletedComment(Long adminId, Long commentId) {
        log.info("event=ADMIN_DELETE_COMMENT adminId={} commentId={} ip={}", adminId, commentId, clientIp());
    }

    public void reportsDismissed(Long adminId, Long postId, int count) {
        log.info("event=REPORTS_DISMISSED adminId={} postId={} count={} ip={}", adminId, postId, count, clientIp());
    }

    /** 신고 승인(docs/41): 글을 지움(정지는 MEMBER_SUSPENDED로 따로 남김). count는 승인한 신고 수. */
    public void reportsResolved(Long adminId, Long postId, long count) {
        log.info("event=POST_REPORTS_RESOLVED adminId={} postId={} count={} ip={}", adminId, postId, count, clientIp());
    }

    public void commentReportsResolved(Long adminId, Long commentId, long count) {
        log.info("event=COMMENT_REPORTS_RESOLVED adminId={} commentId={} count={} ip={}", adminId, commentId, count, clientIp());
    }

    public void commentReportsDismissed(Long adminId, Long commentId, int count) {
        log.info("event=COMMENT_REPORTS_DISMISSED adminId={} commentId={} count={} ip={}", adminId, commentId, count, clientIp());
    }

    /** 쪽지 신고 기각·승인(docs/57). 쪽지마다 신고가 하나라 count는 없고, 쪽지 내용은 남기지 않는다. */
    public void messageReportsDismissed(Long adminId, Long messageId) {
        log.info("event=MESSAGE_REPORTS_DISMISSED adminId={} messageId={} ip={}", adminId, messageId, clientIp());
    }

    public void messageReportsResolved(Long adminId, Long messageId) {
        log.info("event=MESSAGE_REPORTS_RESOLVED adminId={} messageId={} ip={}", adminId, messageId, clientIp());
    }

    /** 처리되지 않은 신고가 기준 수에 이르러 글을 숨김(docs/33). count는 센 신고 수, ip는 마지막으로 신고한 요청이다. */
    public void postAutoHidden(Long postId, long count) {
        log.info("event=POST_AUTO_HIDDEN postId={} count={} ip={}", postId, count, clientIp());
    }

    /** 관리자가 신고를 기각해 숨긴 글을 다시 보이게 함(docs/33). */
    public void postUnhidden(Long adminId, Long postId) {
        log.info("event=POST_UNHIDDEN adminId={} postId={} ip={}", adminId, postId, clientIp());
    }

    public void commentAutoHidden(Long commentId, long count) {
        log.info("event=COMMENT_AUTO_HIDDEN commentId={} count={} ip={}", commentId, count, clientIp());
    }

    public void commentUnhidden(Long adminId, Long commentId) {
        log.info("event=COMMENT_UNHIDDEN adminId={} commentId={} ip={}", adminId, commentId, clientIp());
    }

    public void roleChanged(Long adminId, Long memberId, Role role) {
        log.info("event=ROLE_CHANGED adminId={} memberId={} role={} ip={}", adminId, memberId, role, clientIp());
    }

    /** until이 null이면 영구 정지(docs/21). 사유는 남기지 않는다(DB에 있음). */
    public void memberSuspended(Long adminId, Long memberId, Instant until) {
        log.info("event=MEMBER_SUSPENDED adminId={} memberId={} until={} ip={}",
                adminId, memberId, until == null ? "PERMANENT" : until, clientIp());
    }

    public void memberUnsuspended(Long adminId, Long memberId) {
        log.info("event=MEMBER_UNSUSPENDED adminId={} memberId={} ip={}", adminId, memberId, clientIp());
    }

    /** 소셜 로그인(docs/56). 소셜로 가입한 직후도 포함한다. */
    public void socialLoginSucceeded(Long memberId, SocialProvider provider) {
        log.info("event=SOCIAL_LOGIN_SUCCESS memberId={} provider={} ip={}", memberId, provider, clientIp());
    }

    /** 소셜 로그인·연결 실패. detail은 OAuth 오류 코드이고, 주소로 꾸며 보낼 수 있는 값이라 특수 문자를 바꾸고 자른다. */
    public void socialLoginFailed(SocialLoginError error, String detail) {
        String safe = detail.replaceAll("[^A-Za-z0-9_-]", "?");
        log.warn("event=SOCIAL_LOGIN_FAILURE reason={} detail={} ip={}", error.code(),
                safe.substring(0, Math.min(safe.length(), 50)), clientIp());
    }

    public void socialLinked(Long memberId, SocialProvider provider) {
        log.info("event=SOCIAL_LINKED memberId={} provider={} ip={}", memberId, provider, clientIp());
    }

    public void socialUnlinked(Long memberId, SocialProvider provider) {
        log.info("event=SOCIAL_UNLINKED memberId={} provider={} ip={}", memberId, provider, clientIp());
    }

    private static String subject(Long memberId, String email) {
        return memberId != null ? "memberId=" + memberId : "email=" + maskEmail(email);
    }

    /** {@code abc@example.com} → {@code a***@example.com}. 로그 줄을 꾸며 넣지 못하게 도메인의 특수 문자는 ?로 바꾼다. */
    static String maskEmail(String email) {
        int at = email.lastIndexOf('@');
        if (at <= 0) {
            return "***";
        }
        char first = email.charAt(0);
        String head = Character.isLetterOrDigit(first) ? String.valueOf(first) : "*";
        return head + "***@" + email.substring(at + 1).replaceAll("[^A-Za-z0-9.-]", "?");
    }

    private static String clientIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            return request.getRemoteAddr(); // prod는 프록시가 보낸 X-Forwarded-For로 바뀐 값(forward-headers-strategy)
        }
        return "-";
    }
}
