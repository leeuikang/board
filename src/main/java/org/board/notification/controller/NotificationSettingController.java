package org.board.notification.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.board.global.config.ApiErrors;
import org.board.global.exception.ErrorCode;
import org.board.notification.dto.NotificationSettingsResponse;
import org.board.notification.service.NotificationSettingService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.Map;

/** 알림 설정(docs/39). 종류별로 받을지 정한다. */
@Tag(name = "알림")
@RestController
@RequestMapping("/api/members/me/notification-settings")
public class NotificationSettingController {

    private final NotificationSettingService notificationSettingService;

    public NotificationSettingController(NotificationSettingService notificationSettingService) {
        this.notificationSettingService = notificationSettingService;
    }

    @Operation(summary = "내 알림 설정")
    @GetMapping
    public NotificationSettingsResponse mine(Principal principal) {
        return notificationSettingService.findMine(principal.getName());
    }

    /** 바꿀 종류만 보내도 된다. 예: `{"MENTION": false}`. 응답은 모든 종류의 현재 값이다. */
    @Operation(summary = "알림 설정 바꾸기")
    @ApiErrors({ErrorCode.INVALID_NOTIFICATION_SETTING})
    @PatchMapping
    public NotificationSettingsResponse update(Principal principal, @RequestBody Map<String, Object> changes) {
        return notificationSettingService.update(principal.getName(), changes);
    }
}
