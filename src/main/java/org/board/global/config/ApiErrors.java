package org.board.global.config;

import org.board.global.exception.ErrorCode;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 이 API가 돌려줄 수 있는 오류(docs/19). {@link OpenApiConfig}가 상태 코드별로 묶어 API 문서의 오류 응답과 예시로 만든다.
 * 로그인 필요(401 {@code UNAUTHORIZED})와 요청 값 검증(400)은 자동으로 더하므로 적지 않는다.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ApiErrors {

    ErrorCode[] value();
}
