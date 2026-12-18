package org.board.notification.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.notification.domain.NotificationType;
import org.board.notification.dto.NotificationResponse;
import org.board.notification.dto.UnreadCountResponse;
import org.board.notification.service.NotificationService;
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
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 알림(docs/22)의 상태 코드. */
@WebMvcTest(NotificationController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class NotificationControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    NotificationService notificationService;

    @Test
    void 내_알림_목록은_200이고_알림_항목을_담는다() throws Exception {
        NotificationResponse row = new NotificationResponse(5L, NotificationType.REPLY, 1L, 2L, "닉네임", 9L,
                LocalDateTime.now(), false, null);
        given(notificationService.findMine("user@test.com", 0, 10))
                .willReturn(new PageResponse<>(List.of(row), 0, 10, 1, 1));

        mockMvc.perform(get("/api/members/me/notifications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.content[0].type").value("REPLY"))
                .andExpect(jsonPath("$.content[0].postId").value(1))
                .andExpect(jsonPath("$.content[0].commentId").value(2))
                .andExpect(jsonPath("$.content[0].actor").value("닉네임"))
                .andExpect(jsonPath("$.content[0].actorId").value(9))
                .andExpect(jsonPath("$.content[0].createdAt").exists())
                .andExpect(jsonPath("$.content[0].read").value(false))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void 페이지_값이_범위를_벗어나면_400이다() throws Exception {
        mockMvc.perform(get("/api/members/me/notifications").param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me/notifications").param("size", "0")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/members/me/notifications").param("size", "101")).andExpect(status().isBadRequest());
        verifyNoInteractions(notificationService);
    }

    @Test
    void 안_읽은_알림_수는_200이다() throws Exception {
        given(notificationService.countUnread("user@test.com")).willReturn(new UnreadCountResponse(3));

        mockMvc.perform(get("/api/members/me/notifications/unread-count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(3));
    }

    @Test
    void 읽음과_모두_읽음은_204다() throws Exception {
        mockMvc.perform(post("/api/notifications/5/read")).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/members/me/notifications/read-all")).andExpect(status().isNoContent());

        verify(notificationService).read("user@test.com", 5L);
        verify(notificationService).readAll("user@test.com");
    }

    @Test
    void 없거나_남의_알림을_읽음_처리하면_404다() throws Exception {
        willThrow(new BusinessException(ErrorCode.NOTIFICATION_NOT_FOUND))
                .given(notificationService).read("user@test.com", 9L);

        mockMvc.perform(post("/api/notifications/9/read"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("알림을 찾을 수 없습니다."));
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(get("/api/members/me/notifications")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/notifications/unread-count")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/notifications/5/read")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/members/me/notifications/read-all")).andExpect(status().isUnauthorized());
        verifyNoInteractions(notificationService);
    }
}
