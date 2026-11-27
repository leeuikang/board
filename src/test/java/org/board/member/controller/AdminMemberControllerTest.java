package org.board.member.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Role;
import org.board.member.dto.MemberSuspendRequest;
import org.board.member.dto.RoleChangeRequest;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
}
