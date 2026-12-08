package org.board.member.service;

import org.board.global.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;

/** 이메일 변경 요청 제한(docs/32): 회원마다 1분에 1번, 1시간에 5번. 인증 메일 다시 받기(29)와 따로 센다. */
@Service
public class EmailChangeRateLimiter extends MemberRequestRateLimiter {

    @Autowired
    public EmailChangeRateLimiter(@Value("${board.email-change.request-interval:1m}") Duration interval,
                                  @Value("${board.email-change.hourly-limit:5}") int hourlyLimit) {
        this(interval, hourlyLimit, Clock.systemUTC());
    }

    EmailChangeRateLimiter(Duration interval, int hourlyLimit, Clock clock) {
        super(interval, hourlyLimit, ErrorCode.EMAIL_CHANGE_RATE_LIMITED, clock);
    }
}
