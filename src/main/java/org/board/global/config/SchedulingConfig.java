package org.board.global.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 예약 작업(docs/25). 로그인 방식과 상관없이 켠다: 오래된 알림 정리(NotificationService.deleteOldRead)는 늘,
 * 만료된 리프레시 토큰 정리(RefreshTokenService.deleteExpired)는 그 빈이 있는 JWT 모드에서만 돈다.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
