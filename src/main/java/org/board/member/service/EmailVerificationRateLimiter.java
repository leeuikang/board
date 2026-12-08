package org.board.member.service;

import org.board.global.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;

/** 인증 메일 다시 받기 제한(docs/29): 회원마다 1분에 1번, 1시간에 5번. 가입할 때 보낸 메일도 첫 발송으로 센다. */
@Service
public class EmailVerificationRateLimiter extends MemberRequestRateLimiter {

    @Autowired
    public EmailVerificationRateLimiter(@Value("${board.email-verification.request-interval:1m}") Duration interval,
                                        @Value("${board.email-verification.hourly-limit:5}") int hourlyLimit) {
        this(interval, hourlyLimit, Clock.systemUTC());
    }

    EmailVerificationRateLimiter(Duration interval, int hourlyLimit, Clock clock) {
        super(interval, hourlyLimit, ErrorCode.EMAIL_VERIFICATION_RATE_LIMITED, clock);
    }
}
