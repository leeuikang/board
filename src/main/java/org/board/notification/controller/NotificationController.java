package org.board.notification.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.global.config.ApiErrors;
import org.board.global.dto.PageResponse;
import org.board.global.exception.ErrorCode;
import org.board.notification.dto.NotificationResponse;
import org.board.notification.dto.UnreadCountResponse;
import org.board.notification.service.NotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 알림(docs/22). 클라이언트가 안 읽은 수를 주기적으로 조회한다(폴링). */
@Tag(name = "알림")
@RestController
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @Operation(summary = "내 알림 목록 (최신순)")
    @GetMapping("/api/members/me/notifications")
    public PageResponse<NotificationResponse> myNotifications(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return notificationService.findMine(principal.getName(), page, size);
    }

    @Operation(summary = "안 읽은 알림 수")
    @GetMapping("/api/members/me/notifications/unread-count")
    public UnreadCountResponse unreadCount(Principal principal) {
        return notificationService.countUnread(principal.getName());
    }

    @Operation(summary = "알림 읽음")
    @ApiErrors({ErrorCode.NOTIFICATION_NOT_FOUND})
    @PostMapping("/api/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(Principal principal, @PathVariable Long id) {
        notificationService.read(principal.getName(), id);
    }

    @Operation(summary = "모두 읽음")
    @PostMapping("/api/members/me/notifications/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void readAll(Principal principal) {
        notificationService.readAll(principal.getName());
    }
}
