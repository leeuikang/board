package org.board.member.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Role;
import org.board.member.dto.MemberSuspendRequest;
import org.board.member.dto.RoleChangeRequest;
import org.board.member.dto.SuspendedMemberResponse;
import org.board.member.service.MemberProfileService;
import org.board.member.service.MemberService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminMemberController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "admin@test.com")
class AdminMemberControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    MemberService memberService;

    @MockitoBean
    MemberProfileService memberProfileService;

    private ResultActions changeRole(String body) throws Exception {
        return mockMvc.perform(put("/api/admin/members/role")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void 역할을_바꾸면_204다() throws Exception {
        changeRole("""
                {"email": "user@test.com", "role": "ADMIN"}
                """).andExpect(status().isNoContent());

        verify(memberService).changeRole("admin@test.com", new RoleChangeRequest("user@test.com", Role.ADMIN));
    }

    @Test
    void 이메일이나_역할이_잘못되면_400이다() throws Exception {
        changeRole("""
                {"email": "not-an-email", "role": "ADMIN"}
                """).andExpect(status().isBadRequest());
        changeRole("""
                {"email": "user@test.com"}
                """).andExpect(status().isBadRequest());
        changeRole("""
                {"email": "user@test.com", "role": "OWNER"}
                """).andExpect(status().isBadRequest());

        verifyNoInteractions(memberService);
    }

    @Test
    void 서비스_오류는_정해진_상태_코드가_된다() throws Exception {
        String body = """
                {"email": "user@test.com", "role": "USER"}
                """;
        willThrow(new BusinessException(ErrorCode.FORBIDDEN)).given(memberService).changeRole(anyString(), any());
        changeRole(body).andExpect(status().isForbidden());

        willThrow(new BusinessException(ErrorCode.CANNOT_DEMOTE_ADMIN)).given(memberService).changeRole(anyString(), any());
        changeRole(body).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("관리자는 강등할 수 없습니다."));

        willThrow(new BusinessException(ErrorCode.MEMBER_NOT_FOUND)).given(memberService).changeRole(anyString(), any());
        changeRole(body).andExpect(status().isNotFound());
    }

    private ResultActions suspend(String body) throws Exception {
        return mockMvc.perform(put("/api/admin/members/suspension")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void 정지하면_204이고_days는_빼도_된다() throws Exception {
        suspend("""
                {"email": "user@test.com", "days": 7, "reason": "도배"}
                """).andExpect(status().isNoContent());
        suspend("""
                {"email": "user@test.com", "reason": "도배"}
                """).andExpect(status().isNoContent());

        verify(memberService).suspend("admin@test.com", new MemberSuspendRequest("user@test.com", 7, "도배"));
        verify(memberService).suspend("admin@test.com", new MemberSuspendRequest("user@test.com", null, "도배"));
    }

    @Test
    void 정지_요청_값이_잘못되면_400이다() throws Exception {
        suspend("""
                {"email": "not-an-email", "days": 7, "reason": "도배"}
                """).andExpect(status().isBadRequest());
        suspend("""
                {"email": "user@test.com", "days": 0, "reason": "도배"}
                """).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("days: 정지 기간은 1일 이상이어야 합니다."));
        suspend("""
                {"email": "user@test.com", "days": 366, "reason": "도배"}
                """).andExpect(status().isBadRequest());
        suspend("""
                {"email": "user@test.com", "days": 7, "reason": " "}
                """).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("reason: 정지 사유는 필수입니다."));
        suspend("""
                {"email": "user@test.com", "days": 7, "reason": "%s"}
                """.formatted("가".repeat(201))).andExpect(status().isBadRequest());

        verifyNoInteractions(memberService);
    }

    @Test
    void 해제하면_204이고_이메일이_잘못되면_400이다() throws Exception {
        mockMvc.perform(delete("/api/admin/members/suspension").param("email", "user@test.com"))
                .andExpect(status().isNoContent());
        verify(memberService).unsuspend("admin@test.com", "user@test.com");

        mockMvc.perform(delete("/api/admin/members/suspension").param("email", "not-an-email"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("email: 이메일 형식이 올바르지 않습니다."));
        mockMvc.perform(delete("/api/admin/members/suspension"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 정지_서비스_오류는_정해진_상태_코드가_된다() throws Exception {
        String body = """
                {"email": "user@test.com", "days": 7, "reason": "도배"}
                """;
        willThrow(new BusinessException(ErrorCode.CANNOT_SUSPEND_ADMIN)).given(memberService).suspend(anyString(), any());
        suspend(body).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("관리자는 정지할 수 없습니다."));

        willThrow(new BusinessException(ErrorCode.MEMBER_NOT_FOUND)).given(memberService).suspend(anyString(), any());
        suspend(body).andExpect(status().isNotFound());

        willThrow(new BusinessException(ErrorCode.FORBIDDEN)).given(memberService).unsuspend(anyString(), anyString());
        mockMvc.perform(delete("/api/admin/members/suspension").param("email", "user@test.com"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_401이다() throws Exception {
        changeRole("""
                {"email": "user@test.com", "role": "ADMIN"}
                """).andExpect(status().isUnauthorized());

        verifyNoInteractions(memberService);
    }

    @Test
    void 정지_회원_목록은_200과_페이지다() throws Exception {
        Instant until = Instant.parse("2026-12-08T10:00:00Z");
        Instant at = Instant.parse("2026-12-01T10:00:00Z");
        given(memberService.findSuspended("admin@test.com", "spam", 1, 5)).willReturn(new PageResponse<>(
                List.of(new SuspendedMemberResponse(3L, "user@test.com", "회원", until, "도배", at, 1L),
                        new SuspendedMemberResponse(4L, "perm@test.com", "영구", null, "광고", at, 1L)),
                1, 5, 7, 2));

        mockMvc.perform(get("/api/admin/members/suspended")
                        .param("q", "spam").param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(3))
                .andExpect(jsonPath("$.content[0].email").value("user@test.com"))
                .andExpect(jsonPath("$.content[0].nickname").value("회원"))
                .andExpect(jsonPath("$.content[0].suspendedUntil").value("2026-12-08T10:00:00Z"))
                .andExpect(jsonPath("$.content[0].suspensionReason").value("도배"))
                .andExpect(jsonPath("$.content[0].suspendedAt").value("2026-12-01T10:00:00Z"))
                .andExpect(jsonPath("$.content[0].suspendedById").value(1))
                .andExpect(jsonPath("$.content[1].suspendedUntil").doesNotExist())
                .andExpect(jsonPath("$.totalElements").value(7));
    }

    @Test
    void 정지_회원_목록의_기본값은_첫_페이지_10개이고_q는_없다() throws Exception {
        given(memberService.findSuspended(anyString(), any(), anyInt(), anyInt()))
                .willReturn(new PageResponse<>(List.of(), 0, 10, 0, 0));

        mockMvc.perform(get("/api/admin/members/suspended")).andExpect(status().isOk());

        verify(memberService).findSuspended("admin@test.com", null, 0, 10);
    }

    @Test
    void 정지_회원_목록의_페이지_값이나_q가_범위를_벗어나면_400이다() throws Exception {
        mockMvc.perform(get("/api/admin/members/suspended").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("page: 0 이상이어야 합니다."));
        mockMvc.perform(get("/api/admin/members/suspended").param("size", "0")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/admin/members/suspended").param("size", "101")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/admin/members/suspended").param("page", "abc")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/admin/members/suspended").param("q", "가".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("q: 100자 이하여야 합니다."));

        verifyNoInteractions(memberService);
    }

    @Test
    void 정지_회원_목록은_관리자가_아니면_403이다() throws Exception {
        given(memberService.findSuspended(anyString(), any(), anyInt(), anyInt()))
                .willThrow(new BusinessException(ErrorCode.FORBIDDEN));

        mockMvc.perform(get("/api/admin/members/suspended")).andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_정지_회원_목록도_401이다() throws Exception {
        mockMvc.perform(get("/api/admin/members/suspended")).andExpect(status().isUnauthorized());

        verifyNoInteractions(memberService);
    }
}
