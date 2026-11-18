package org.board.global.config;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * 컨트롤러 슬라이스 테스트용. {@code @WithMockUser}는 실제 회원·로그인 시각이 없으므로 로그인 상태 검사를 통과시킨다.
 * 실제 검사는 {@code CredentialsCheckIntegrationTest} 등 통합 테스트에서 확인한다.
 */
@TestConfiguration
public class PermitAllLoginStateChecker {

    @Bean
    LoginStateChecker loginStateChecker() {
        return (authentication, request) -> true;
    }
}
