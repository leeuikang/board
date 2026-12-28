package org.board.member.controller;

import org.board.global.config.SecurityConfig;
import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.global.exception.MemberSuspendedException;
import org.board.global.exception.RateLimitException;
import org.board.member.dto.EmailChangeRequest;
import org.board.member.dto.LoginRequest;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.MemberSignUpRequest;
import org.board.member.dto.MemberUpdateRequest;
import org.board.member.dto.MemberWithdrawRequest;
import org.board.member.dto.PasswordChangeRequest;
import org.board.member.dto.PasswordResetConfirmRequest;
import org.board.member.service.AuthService;
import org.board.member.service.EmailChangeService;
import org.board.member.service.EmailVerificationService;
import org.board.member.service.MemberService;
import org.board.member.service.PasswordResetService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({MemberController.class, AuthController.class})
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
class MemberControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    MemberService memberService;

    @MockitoBean
    AuthService authService;

    @MockitoBean
    PasswordResetService passwordResetService;

    @MockitoBean
    EmailVerificationService emailVerificationService;

    @MockitoBean
    EmailChangeService emailChangeService;

    private final MemberResponse response = new MemberResponse(1L, "a@test.com", "닉네임", null, null, true, true, false, null, null);

    @Test
    @WithAnonymousUser
    void 가입하면_201과_회원_정보를_반환한다() throws Exception {
        given(memberService.signUp(any(MemberSignUpRequest.class))).willReturn(response);

        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "a@test.com", "password": "password1", "nickname": "닉네임"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.email").value("a@test.com"))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    @WithAnonymousUser
    void 중복_이메일이면_409를_반환한다() throws Exception {
        given(memberService.signUp(any(MemberSignUpRequest.class)))
                .willThrow(new BusinessException(ErrorCode.DUPLICATE_EMAIL));

        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "a@test.com", "password": "password1", "nickname": "닉네임"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("이미 가입된 이메일입니다."));
    }

    @Test
    @WithAnonymousUser
    void 이메일_형식이_틀리면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "not-an-email", "password": "password1", "nickname": "닉네임"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("email: 이메일 형식이 올바르지 않습니다."));
    }

    @Test
    @WithAnonymousUser
    void 비밀번호가_8자_미만이면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "a@test.com", "password": "short", "nickname": "닉네임"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("password: 비밀번호는 8자 이상 50자 이하여야 합니다."));
    }

    @Test
    @WithAnonymousUser
    void 비밀번호가_50자를_넘으면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "a@test.com", "password": "%s", "nickname": "닉네임"}
                                """.formatted("a".repeat(51))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("password: 비밀번호는 8자 이상 50자 이하여야 합니다."));
    }

    @Test
    @WithAnonymousUser
    void 닉네임이_20자를_넘으면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "a@test.com", "password": "password1", "nickname": "%s"}
                                """.formatted("가".repeat(21))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("nickname: 닉네임은 20자 이하여야 합니다."));
    }

    @Test
    @WithAnonymousUser
    void 형식은_맞지만_255자를_넘는_이메일이면_400을_반환한다() throws Exception {
        String email = "a".repeat(64) + "@" + ("b".repeat(60) + ".").repeat(4) + "com"; // 312자
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password1", "nickname": "닉네임"}
                                """.formatted(email)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("email: 이메일은 255자 이하여야 합니다."));
    }

    @Test
    @WithAnonymousUser
    void 로그인하면_200과_회원_정보를_반환한다() throws Exception {
        given(authService.authenticate(any(LoginRequest.class)))
                .willReturn(UsernamePasswordAuthenticationToken.authenticated(
                        "a@test.com", null, List.of()));
        given(memberService.findByEmail("a@test.com")).willReturn(response);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "a@test.com", "password": "password1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("닉네임"));
    }

    @Test
    @WithAnonymousUser
    void 로그인에_실패하면_401을_반환한다() throws Exception {
        given(authService.authenticate(any(LoginRequest.class)))
                .willThrow(new BusinessException(ErrorCode.LOGIN_FAILED));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "a@test.com", "password": "wrong"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("이메일 또는 비밀번호가 올바르지 않습니다."));
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 내_정보는_200을_반환한다() throws Exception {
        given(memberService.findByEmail("a@test.com")).willReturn(response);

        mockMvc.perform(get("/api/members/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("a@test.com"))
                .andExpect(jsonPath("$.emailVerified").value(true));
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_내_정보를_조회하면_401을_반환한다() throws Exception {
        mockMvc.perform(get("/api/members/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));
    }

    @Test
    @WithMockUser
    void 로그아웃하면_204를_반환한다() throws Exception {
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isNoContent());
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 닉네임을_수정하면_200과_회원_정보를_반환한다() throws Exception {
        given(memberService.updateMe(eq("a@test.com"), any(MemberUpdateRequest.class)))
                .willReturn(new MemberResponse(1L, "a@test.com", "새닉", null, null, true, true, false, null, null));

        mockMvc.perform(patch("/api/members/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nickname": "새닉"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("새닉"));
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 닉네임이_20자를_넘거나_비어_있으면_수정은_400이다() throws Exception {
        mockMvc.perform(patch("/api/members/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nickname": "%s"}
                                """.formatted("가".repeat(21))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("nickname: 닉네임은 20자 이하여야 합니다."));
        mockMvc.perform(patch("/api/members/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nickname": " "}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 비밀번호를_바꾸면_204이다() throws Exception {
        mockMvc.perform(put("/api/members/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "newpassword2"}
                                """))
                .andExpect(status().isNoContent());

        verify(memberService).changePassword(eq("a@test.com"), any(PasswordChangeRequest.class));
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 현재_비밀번호가_틀리면_비밀번호_변경은_400이다() throws Exception {
        willThrow(new BusinessException(ErrorCode.WRONG_PASSWORD))
                .given(memberService).changePassword(eq("a@test.com"), any(PasswordChangeRequest.class));

        mockMvc.perform(put("/api/members/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "wrong", "newPassword": "newpassword2"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("현재 비밀번호가 올바르지 않습니다."));
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 새_비밀번호가_8자_미만이면_비밀번호_변경은_400이다() throws Exception {
        mockMvc.perform(put("/api/members/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "short"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("newPassword: 비밀번호는 8자 이상 50자 이하여야 합니다."));
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 탈퇴하면_204이다() throws Exception {
        mockMvc.perform(delete("/api/members/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        verify(memberService).withdraw(eq("a@test.com"), any(MemberWithdrawRequest.class));
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 탈퇴할_때_비밀번호가_틀리면_400이다() throws Exception {
        willThrow(new BusinessException(ErrorCode.WRONG_PASSWORD))
                .given(memberService).withdraw(eq("a@test.com"), any(MemberWithdrawRequest.class));

        mockMvc.perform(delete("/api/members/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "wrong"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("현재 비밀번호가 올바르지 않습니다."));
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 탈퇴_본문이_없거나_비밀번호가_비어_있으면_400이다() throws Exception {
        mockMvc.perform(delete("/api/members/me"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(delete("/api/members/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": ""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("password: 비밀번호는 필수입니다."));
        verify(memberService, never()).withdraw(any(), any());
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_수정_비밀번호변경_탈퇴를_하면_401이다() throws Exception {
        mockMvc.perform(patch("/api/members/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nickname": "새닉"}
                                """))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/members/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "password1", "newPassword": "newpassword2"}
                                """))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/members/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password": "password1"}
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithAnonymousUser
    void 재설정_메일을_요청하면_로그인_없이_204다() throws Exception {
        mockMvc.perform(post("/api/auth/password-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "a@test.com"}
                                """))
                .andExpect(status().isNoContent());

        verify(passwordResetService).requestReset("a@test.com");
    }

    @Test
    @WithAnonymousUser
    void 재설정_메일_요청의_이메일_형식이_틀리면_400이고_서비스를_부르지_않는다() throws Exception {
        mockMvc.perform(post("/api/auth/password-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "not-an-email"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("email: 이메일 형식이 올바르지 않습니다."));

        verify(passwordResetService, never()).requestReset(any());
    }

    @Test
    @WithAnonymousUser
    void 재설정_메일을_너무_자주_요청하면_429와_Retry_After() throws Exception {
        willThrow(new RateLimitException(ErrorCode.PASSWORD_RESET_RATE_LIMITED, 42))
                .given(passwordResetService).requestReset("a@test.com");

        mockMvc.perform(post("/api/auth/password-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "a@test.com"}
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "42"));
    }

    @Test
    @WithAnonymousUser
    void 토큰으로_재설정하면_로그인_없이_204다() throws Exception {
        mockMvc.perform(post("/api/auth/password-reset/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": "raw-token", "newPassword": "new-password1"}
                                """))
                .andExpect(status().isNoContent());

        verify(passwordResetService).confirm(new PasswordResetConfirmRequest("raw-token", "new-password1"));
    }

    @Test
    @WithAnonymousUser
    void 잘못된_토큰이면_400() throws Exception {
        willThrow(new BusinessException(ErrorCode.INVALID_PASSWORD_RESET_TOKEN))
                .given(passwordResetService).confirm(any());

        mockMvc.perform(post("/api/auth/password-reset/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": "bad-token", "newPassword": "new-password1"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("token: 잘못되었거나 만료된 링크입니다. 비밀번호 재설정을 다시 요청해 주세요."));
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 인증_메일을_다시_받으면_204다() throws Exception {
        mockMvc.perform(post("/api/members/me/email-verification"))
                .andExpect(status().isNoContent());

        verify(emailVerificationService).resend("a@test.com");
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_인증_메일을_다시_받으면_401이다() throws Exception {
        mockMvc.perform(post("/api/members/me/email-verification"))
                .andExpect(status().isUnauthorized());

        verify(emailVerificationService, never()).resend(any());
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 인증_메일을_너무_자주_받으면_429와_Retry_After() throws Exception {
        willThrow(new RateLimitException(ErrorCode.EMAIL_VERIFICATION_RATE_LIMITED, 42))
                .given(emailVerificationService).resend("a@test.com");

        mockMvc.perform(post("/api/members/me/email-verification"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "42"))
                .andExpect(jsonPath("$.message").value("인증 메일을 너무 자주 요청했습니다. 잠시 후 다시 시도해 주세요."));
    }

    @Test
    @WithAnonymousUser
    void 토큰으로_이메일을_인증하면_로그인_없이_204다() throws Exception {
        mockMvc.perform(post("/api/auth/email-verification/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": "raw-token"}
                                """))
                .andExpect(status().isNoContent());

        verify(emailVerificationService).confirm("raw-token");
    }

    @Test
    @WithAnonymousUser
    void 인증_토큰이_비어_있으면_400이고_서비스를_부르지_않는다() throws Exception {
        mockMvc.perform(post("/api/auth/email-verification/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": " "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("token: 토큰은 필수입니다."));

        verify(emailVerificationService, never()).confirm(any());
    }

    @Test
    @WithAnonymousUser
    void 잘못된_인증_토큰이면_400() throws Exception {
        willThrow(new BusinessException(ErrorCode.INVALID_EMAIL_VERIFICATION_TOKEN))
                .given(emailVerificationService).confirm(any());

        mockMvc.perform(post("/api/auth/email-verification/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": "bad-token"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("token: 잘못되었거나 만료된 링크입니다. 인증 메일을 다시 요청해 주세요."));
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 이메일_변경을_요청하면_204다() throws Exception {
        mockMvc.perform(post("/api/members/me/email-change")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"newEmail": "b@test.com", "password": "password1"}
                                """))
                .andExpect(status().isNoContent());

        verify(memberService).requestEmailChange("a@test.com", new EmailChangeRequest("b@test.com", "password1"));
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 새_이메일_형식이_잘못됐거나_비밀번호가_비면_400이고_서비스를_부르지_않는다() throws Exception {
        mockMvc.perform(post("/api/members/me/email-change")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"newEmail": "not-an-email", "password": "password1"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("newEmail: 이메일 형식이 올바르지 않습니다."));
        mockMvc.perform(post("/api/members/me/email-change")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"newEmail": "%s@test.com", "password": "password1"}
                                """.formatted("a".repeat(250))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/members/me/email-change")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"newEmail": "b@test.com", "password": ""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("password: 비밀번호는 필수입니다."));

        verify(memberService, never()).requestEmailChange(any(), any());
    }

    @Test
    @WithAnonymousUser
    void 로그인_없이_이메일_변경을_요청하면_401이다() throws Exception {
        mockMvc.perform(post("/api/members/me/email-change")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"newEmail": "b@test.com", "password": "password1"}
                                """))
                .andExpect(status().isUnauthorized());

        verify(memberService, never()).requestEmailChange(any(), any());
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 이메일_변경_요청이_서비스에서_거절되면_그_상태_코드다() throws Exception {
        willThrow(new BusinessException(ErrorCode.SAME_EMAIL))
                .willThrow(new BusinessException(ErrorCode.DUPLICATE_EMAIL))
                .willThrow(new RateLimitException(ErrorCode.EMAIL_CHANGE_RATE_LIMITED, 30))
                .given(memberService).requestEmailChange(eq("a@test.com"), any());
        String body = """
                {"newEmail": "b@test.com", "password": "password1"}
                """;

        mockMvc.perform(post("/api/members/me/email-change").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("newEmail: 지금 이메일과 같습니다."));
        mockMvc.perform(post("/api/members/me/email-change").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이미 가입된 이메일입니다."));
        mockMvc.perform(post("/api/members/me/email-change").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.message").value("이메일 변경을 너무 자주 요청했습니다. 잠시 후 다시 시도해 주세요."));
    }

    @Test
    @WithAnonymousUser
    void 토큰으로_이메일_변경을_확인하면_로그인_없이_204다() throws Exception {
        mockMvc.perform(post("/api/auth/email-change/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": "raw-token"}
                                """))
                .andExpect(status().isNoContent());

        verify(emailChangeService).confirm("raw-token");
    }

    @Test
    @WithAnonymousUser
    void 이메일_변경_토큰이_비면_400이고_잘못됐으면_400_그_사이_가입됐으면_409() throws Exception {
        mockMvc.perform(post("/api/auth/email-change/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": " "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("token: 토큰은 필수입니다."));
        verify(emailChangeService, never()).confirm(any());

        willThrow(new BusinessException(ErrorCode.INVALID_EMAIL_CHANGE_TOKEN))
                .willThrow(new BusinessException(ErrorCode.DUPLICATE_EMAIL))
                .given(emailChangeService).confirm(any());
        String body = """
                {"token": "some-token"}
                """;
        mockMvc.perform(post("/api/auth/email-change/confirm").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("token: 잘못되었거나 만료된 링크입니다. 이메일 변경을 다시 요청해 주세요."));
        mockMvc.perform(post("/api/auth/email-change/confirm").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = "a@test.com")
    void 정지된_회원이나_정지_중에_탈퇴한_이메일이면_이메일_변경_요청은_403() throws Exception {
        willThrow(new MemberSuspendedException(Instant.parse("2026-12-31T00:00:00Z")))
                .willThrow(new MemberSuspendedException(ErrorCode.EMAIL_CHANGE_SUSPENDED, null))
                .given(memberService).requestEmailChange(eq("a@test.com"), any());
        String body = """
                {"newEmail": "b@test.com", "password": "password1"}
                """;

        mockMvc.perform(post("/api/members/me/email-change").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("정지된 회원입니다. (2026-12-31T00:00:00Z 까지)"));
        mockMvc.perform(post("/api/members/me/email-change").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("정지 중에 탈퇴한 이메일은 정지가 끝날 때까지 쓸 수 없습니다. (영구 정지)"));
    }
}
