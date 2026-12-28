package org.board.member.service;

import org.board.global.exception.ErrorCode;
import org.board.global.exception.RateLimitException;
import org.board.member.domain.Member;
import org.board.member.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.board.member.service.WriteRateLimiter.Target.COMMENT;
import static org.board.member.service.WriteRateLimiter.Target.POST;

class WriteRateLimiterTest {

    LoginAttemptServiceTest.MutableClock clock = new LoginAttemptServiceTest.MutableClock();
    WriteRateLimiter limiter = new WriteRateLimiter(3, 10, 5, 10, 5, Duration.ofMinutes(1), clock);

    Member alice = member(1L);
    Member bob = member(2L);

    private static Member member(long id) {
        Member member = new Member("m" + id + "@x.com", "pw", "회원");
        ReflectionTestUtils.setField(member, "id", id);
        return member;
    }

    private void write(WriteRateLimiter.Target target, Member member, int times) {
        for (int i = 0; i < times; i++) {
            limiter.checkAllowed(target, member);
            limiter.record(target, member);
        }
    }

    @Test
    void 한도만큼_쓰면_다음_작성은_429이고_남은_초를_알려_준다() {
        write(POST, alice, 3);
        clock.now = clock.now.plusSeconds(20);

        RateLimitException e = catchThrowableOfType(RateLimitException.class,
                () -> limiter.checkAllowed(POST, alice));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.POST_RATE_LIMITED);
        assertThat(e.getRetryAfterSeconds()).isEqualTo(40);
    }

    @Test
    void 남은_시간이_1초_미만이면_올림해서_1초다() {
        write(POST, alice, 3);
        clock.now = clock.now.plusMillis(59_500);

        RateLimitException e = catchThrowableOfType(RateLimitException.class,
                () -> limiter.checkAllowed(POST, alice));

        assertThat(e.getRetryAfterSeconds()).isEqualTo(1);
    }

    @Test
    void 기준_시간이_지나면_다시_쓸_수_있다() {
        write(POST, alice, 3);
        clock.now = clock.now.plusSeconds(60);

        assertThatCode(() -> write(POST, alice, 3)).doesNotThrowAnyException();
    }

    @Test
    void 가장_오래된_기록만_지나면_하나만_더_쓸_수_있다_슬라이딩_윈도() {
        write(POST, alice, 1);
        clock.now = clock.now.plusSeconds(30);
        write(POST, alice, 2);
        clock.now = clock.now.plusSeconds(30); // 첫 기록만 기준 시간이 지났다

        write(POST, alice, 1);
        RateLimitException e = catchThrowableOfType(RateLimitException.class,
                () -> limiter.checkAllowed(POST, alice));
        assertThat(e.getRetryAfterSeconds()).isEqualTo(30);
    }

    @Test
    void 댓글_한도는_글과_따로_센다() {
        write(POST, alice, 3);
        write(COMMENT, alice, 10);

        RateLimitException e = catchThrowableOfType(RateLimitException.class,
                () -> limiter.checkAllowed(COMMENT, alice));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMMENT_RATE_LIMITED);
    }

    @Test
    void 파일_올리기_한도는_글과_따로_센다() {
        write(POST, alice, 3);
        write(WriteRateLimiter.Target.ATTACHMENT, alice, 10);

        RateLimitException e = catchThrowableOfType(RateLimitException.class,
                () -> limiter.checkAllowed(WriteRateLimiter.Target.ATTACHMENT, alice));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ATTACHMENT_RATE_LIMITED);
    }

    @Test
    void 쪽지는_글_댓글과_따로_세고_한도와_메시지가_다르다() {
        write(POST, alice, 3);
        write(WriteRateLimiter.Target.MESSAGE, alice, 5);

        RateLimitException e = catchThrowableOfType(RateLimitException.class,
                () -> limiter.checkAllowed(WriteRateLimiter.Target.MESSAGE, alice));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.MESSAGE_RATE_LIMITED);
    }

    @Test
    void 다른_회원은_영향을_받지_않는다() {
        write(POST, alice, 3);

        assertThatCode(() -> write(POST, bob, 3)).doesNotThrowAnyException();
    }

    @Test
    void 확인만_하고_기록하지_않은_작성은_세지_않는다() {
        for (int i = 0; i < 5; i++) {
            limiter.checkAllowed(POST, alice); // 이후 실패한 요청(404 등)
        }

        assertThatCode(() -> write(POST, alice, 3)).doesNotThrowAnyException();
    }

    @Test
    void 관리자는_제한하지_않는다() {
        Member admin = member(3L);
        admin.changeRole(Role.ADMIN);

        assertThatCode(() -> write(POST, admin, 10)).doesNotThrowAnyException();
    }
}
