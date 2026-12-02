package org.board.global.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * 비동기 실행(docs/28). 메일은 요청 트랜잭션이 커밋된 뒤 별도 스레드에서 보내, 응답이 메일 서버 속도와 무관하게 한다.
 * 실행기는 Spring Boot가 만드는 기본 실행기({@code applicationTaskExecutor})다.
 */
@Configuration
@EnableAsync
public class AsyncConfig {
}
