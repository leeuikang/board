package org.board.audit.controller;

import org.board.audit.domain.AdminAuditAction;
import org.board.audit.domain.AdminAuditTargetType;
import org.board.audit.dto.AdminAuditLogResponse;
import org.board.audit.service.AdminAuditLogService;
import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 관리자 작업 기록(docs/40)의 상태 코드. */
@WebMvcTest(AdminAuditLogController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "admin@test.com")
class AdminAuditLogControllerTest {

    static final String URL = "/api/admin/audit-logs";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    AdminAuditLogService adminAuditLogService;

    @Test
    void 작업_기록은_200이고_항목을_담는다() throws Exception {
        AdminAuditLogResponse row = new AdminAuditLogResponse(3L, 1L, "관리자", AdminAuditAction.MEMBER_SUSPENDED,
                AdminAuditTargetType.MEMBER, "7", "PERMANENT", LocalDateTime.now());
        given(adminAuditLogService.findAll("admin@test.com", null, null, 0, 10))
                .willReturn(new PageResponse<>(List.of(row), 0, 10, 1, 1));

        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(3))
                .andExpect(jsonPath("$.content[0].adminId").value(1))
                .andExpect(jsonPath("$.content[0].adminNickname").value("관리자"))
                .andExpect(jsonPath("$.content[0].action").value("MEMBER_SUSPENDED"))
                .andExpect(jsonPath("$.content[0].targetType").value("MEMBER"))
                .andExpect(jsonPath("$.content[0].targetId").value("7"))
                .andExpect(jsonPath("$.content[0].detail").value("PERMANENT"))
                .andExpect(jsonPath("$.content[0].createdAt").exists())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void 관리자와_작업으로_거른다() throws Exception {
        given(adminAuditLogService.findAll("admin@test.com", 5L, AdminAuditAction.POST_DELETED, 1, 20))
                .willReturn(new PageResponse<>(List.of(), 1, 20, 0, 0));

        mockMvc.perform(get(URL).param("adminId", "5").param("action", "POST_DELETED")
                        .param("page", "1").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void 모르는_action_숫자가_아닌_adminId_범위를_벗어난_페이지는_400이다() throws Exception {
        mockMvc.perform(get(URL).param("action", "LOGIN_FAILED")).andExpect(status().isBadRequest());
        mockMvc.perform(get(URL).param("adminId", "abc")).andExpect(status().isBadRequest());
        mockMvc.perform(get(URL).param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get(URL).param("size", "101")).andExpect(status().isBadRequest());
        verifyNoInteractions(adminAuditLogService);
    }

    @Test
    void 관리자가_아니면_403이다() throws Exception {
        given(adminAuditLogService.findAll("admin@test.com", null, null, 0, 10))
                .willThrow(new BusinessException(ErrorCode.FORBIDDEN));

        mockMvc.perform(get(URL)).andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        verifyNoInteractions(adminAuditLogService);
    }
}
