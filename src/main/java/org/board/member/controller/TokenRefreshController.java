package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.board.global.config.ApiErrors;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.TokenRefreshResponse;
import org.board.member.service.JwtTokenService;
import org.board.member.service.RefreshTokenService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** JWT 모드에서만 있다. 액세스 토큰이 만료된 뒤에 부르므로 공개 경로이고, 리프레시 토큰 쿠키만으로 확인한다. */
@Tag(name = "인증")
@RestController
@RequestMapping("/api/auth")
@ConditionalOnProperty(name = "board.auth.mode", havingValue = "jwt")
public class TokenRefreshController {

    private final RefreshTokenService refreshTokenService;
    private final JwtTokenService jwtTokenService;
    private final RefreshTokenCookies refreshTokenCookies;

    public TokenRefreshController(RefreshTokenService refreshTokenService, JwtTokenService jwtTokenService,
                                  RefreshTokenCookies refreshTokenCookies) {
        this.refreshTokenService = refreshTokenService;
        this.jwtTokenService = jwtTokenService;
        this.refreshTokenCookies = refreshTokenCookies;
    }

    /** 실패하면 쓸 수 없는 쿠키를 지워, 클라이언트가 같은 쿠키로 계속 재시도하지 않게 한다. */
    @Operation(summary = "토큰 재발급 (JWT 모드, 리프레시 토큰 쿠키)")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.UNAUTHORIZED})
    @PostMapping("/refresh")
    public TokenRefreshResponse refresh(
            @CookieValue(name = RefreshTokenCookies.NAME, required = false) String refreshToken,
            HttpServletResponse response) {
        try {
            if (refreshToken == null || refreshToken.isEmpty()) {
                throw new BusinessException(ErrorCode.UNAUTHORIZED);
            }
            RefreshTokenService.Rotation rotation = refreshTokenService.rotate(refreshToken);
            response.addHeader(HttpHeaders.SET_COOKIE, refreshTokenCookies.create(rotation.refreshToken()));
            return new TokenRefreshResponse(jwtTokenService.issue(rotation.email()), "Bearer");
        } catch (BusinessException e) {
            response.addHeader(HttpHeaders.SET_COOKIE, refreshTokenCookies.clear());
            throw e;
        }
    }
}
