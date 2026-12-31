package org.board.notification.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.notification.domain.NotificationType;
import org.board.notification.dto.NotificationSettingsResponse;
import org.board.notification.service.NotificationSettingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 알림 설정(docs/39)의 상태 코드. 값 검증은 NotificationSettingServiceTest에서 본다. */
@WebMvcTest(NotificationSettingController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class NotificationSettingControllerTest {

    static final String URL = "/api/members/me/notification-settings";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    NotificationSettingService notificationSettingService;

    @Test
    void 내_알림_설정은_200이고_모든_종류의_값을_담는다() throws Exception {
        given(notificationSettingService.findMine("user@test.com"))
                .willReturn(NotificationSettingsResponse.fromDisabled(List.of(NotificationType.REPLY)));

        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"COMMENT": true, "REPLY": false, "MENTION": true, "REPORT_PROCESSED": true,
                         "SUBSCRIBED_COMMENT": true}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void 바꾸면_200이고_바뀐_설정을_돌려준다() throws Exception {
        given(notificationSettingService.update("user@test.com", Map.of("MENTION", false)))
                .willReturn(NotificationSettingsResponse.fromDisabled(List.of(NotificationType.MENTION)));

        mockMvc.perform(patch(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"MENTION": false}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.COMMENT").value(true))
                .andExpect(jsonPath("$.REPLY").value(true))
                .andExpect(jsonPath("$.MENTION").value(false));
    }

    @Test
    void 모르는_종류나_잘못된_값은_400이다() throws Exception {
        given(notificationSettingService.update(eq("user@test.com"), any()))
                .willThrow(new BusinessException(ErrorCode.INVALID_NOTIFICATION_SETTING));

        mockMvc.perform(patch(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"LIKE": false}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("알림 종류는 COMMENT, REPLY, MENTION, REPORT_PROCESSED, SUBSCRIBED_COMMENT 중 하나이고 값은 true 또는 false여야 합니다."));
    }

    @Test
    void 본문이_없거나_객체가_아니면_400이다() throws Exception {
        mockMvc.perform(patch(URL).contentType(MediaType.APPLICATION_JSON)).andExpect(status().isBadRequest());
        mockMvc.perform(patch(URL).contentType(MediaType.APPLICATION_JSON).content("[false]"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch(URL).contentType(MediaType.APPLICATION_JSON).content("false"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(notificationSettingService);
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mockMvc.perform(patch(URL).contentType(MediaType.APPLICATION_JSON).content("{\"MENTION\": false}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(notificationSettingService);
    }

    @Test
    void 탈퇴와_겹쳐_회원이_없으면_401이다() throws Exception {
        given(notificationSettingService.update(eq("user@test.com"), any()))
                .willThrow(new BusinessException(ErrorCode.UNAUTHORIZED));

        mockMvc.perform(patch(URL).contentType(MediaType.APPLICATION_JSON).content("{\"MENTION\": false}"))
                .andExpect(status().isUnauthorized());
    }
}
