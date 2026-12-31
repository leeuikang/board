package org.board.post.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.global.config.ApiErrors;
import org.board.global.dto.PageResponse;
import org.board.global.exception.ErrorCode;
import org.board.post.dto.SubscribedPostResponse;
import org.board.post.service.PostSubscriptionService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 글 구독(docs/61). 구독한 글에 새 댓글이 달리면 SUBSCRIBED_COMMENT 알림을 받는다. */
@Tag(name = "글 구독")
@RestController
public class PostSubscriptionController {

    private final PostSubscriptionService postSubscriptionService;

    public PostSubscriptionController(PostSubscriptionService postSubscriptionService) {
        this.postSubscriptionService = postSubscriptionService;
    }

    @Operation(summary = "글 구독 (이미 구독했어도 204)",
            description = "남의 글에 새 최상위 댓글이 달리면 알림을 받는다. 내 글은 400. 최대 1,000개.")
    @ApiErrors({ErrorCode.CANNOT_SUBSCRIBE_OWN_POST, ErrorCode.POST_NOT_FOUND, ErrorCode.SUBSCRIPTION_LIMIT_EXCEEDED})
    @PostMapping("/api/posts/{id}/subscription")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void subscribe(Principal principal, @PathVariable Long id) {
        postSubscriptionService.subscribe(principal.getName(), id);
    }

    @Operation(summary = "글 구독 취소 (구독하지 않았어도 204)")
    @ApiErrors({ErrorCode.POST_NOT_FOUND})
    @DeleteMapping("/api/posts/{id}/subscription")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsubscribe(Principal principal, @PathVariable Long id) {
        postSubscriptionService.unsubscribe(principal.getName(), id);
    }

    @Operation(summary = "내 구독 목록 (최근 구독 순)")
    @GetMapping("/api/members/me/subscriptions")
    public PageResponse<SubscribedPostResponse> mySubscriptions(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return postSubscriptionService.findMine(principal.getName(), page, size);
    }
}
