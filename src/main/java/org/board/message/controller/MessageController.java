package org.board.message.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.global.config.ApiErrors;
import org.board.global.dto.PageResponse;
import org.board.global.exception.ErrorCode;
import org.board.message.dto.MessageResponse;
import org.board.message.dto.MessageSendRequest;
import org.board.message.service.MessageService;
import org.board.notification.dto.UnreadCountResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 회원끼리 주고받는 1:1 쪽지(docs/55). */
@Tag(name = "쪽지")
@RestController
public class MessageController {

    private final MessageService messageService;

    public MessageController(MessageService messageService) {
        this.messageService = messageService;
    }

    @Operation(summary = "쪽지 보내기")
    @ApiErrors({ErrorCode.CANNOT_MESSAGE_SELF, ErrorCode.MEMBER_SUSPENDED, ErrorCode.EMAIL_NOT_VERIFIED,
            ErrorCode.MEMBER_NOT_FOUND, ErrorCode.MEMBER_WITHDRAWN, ErrorCode.CANNOT_MESSAGE_BLOCKED,
            ErrorCode.MESSAGE_RATE_LIMITED})
    @PostMapping("/api/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public MessageResponse send(Principal principal, @Valid @RequestBody MessageSendRequest request) {
        return messageService.send(principal.getName(), request);
    }

    @Operation(summary = "받은 쪽지 목록 (최신순)")
    @GetMapping("/api/members/me/messages/received")
    public PageResponse<MessageResponse> received(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return messageService.findReceived(principal.getName(), page, size);
    }

    @Operation(summary = "보낸 쪽지 목록 (최신순)", description = "read는 상대가 읽었는지다.")
    @GetMapping("/api/members/me/messages/sent")
    public PageResponse<MessageResponse> sent(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return messageService.findSent(principal.getName(), page, size);
    }

    @Operation(summary = "안 읽은 쪽지 수")
    @GetMapping("/api/members/me/messages/unread-count")
    public UnreadCountResponse unreadCount(Principal principal) {
        return messageService.countUnread(principal.getName());
    }

    @Operation(summary = "쪽지 읽음 (이미 읽었어도 204)")
    @ApiErrors({ErrorCode.MESSAGE_NOT_FOUND})
    @PostMapping("/api/messages/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(Principal principal, @PathVariable Long id) {
        messageService.read(principal.getName(), id);
    }

    @Operation(summary = "쪽지 지우기 (내 쪽지함에서만)")
    @ApiErrors({ErrorCode.MESSAGE_NOT_FOUND})
    @DeleteMapping("/api/messages/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal principal, @PathVariable Long id) {
        messageService.delete(principal.getName(), id);
    }
}
