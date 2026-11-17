package org.board.member.controller;

import org.board.global.config.SecurityConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.LoginRequest;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.MemberSignUpRequest;
import org.board.member.service.AuthService;
import org.board.member.service.MemberService;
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

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({MemberController.class, AuthController.class})
@Import(SecurityConfig.class)
class MemberControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    MemberService memberService;

    @MockitoBean
    AuthService authService;

    private final MemberResponse response = new MemberResponse(1L, "a@test.com", "닉네임");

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
                .andExpect(jsonPath("$.email").value("a@test.com"));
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
}
