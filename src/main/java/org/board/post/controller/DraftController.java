package org.board.post.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.board.global.config.ApiErrors;
import org.board.global.dto.PageResponse;
import org.board.global.exception.ErrorCode;
import org.board.post.dto.DraftRequest;
import org.board.post.dto.DraftResponse;
import org.board.post.dto.DraftSummaryResponse;
import org.board.post.dto.PostResponse;
import org.board.post.service.DraftService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 임시 저장(docs/35). 모두 로그인 필요, 본인의 임시 글만 다룬다. */
@Tag(name = "임시 저장")
@RestController
@RequestMapping("/api/drafts")
public class DraftController {

    private final DraftService draftService;

    public DraftController(DraftService draftService) {
        this.draftService = draftService;
    }

    @Operation(summary = "임시 저장 (최대 20개, 제목이나 본문 중 하나는 필요)")
    @ApiErrors({ErrorCode.EMPTY_DRAFT, ErrorCode.DRAFT_LIMIT_EXCEEDED})
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DraftResponse create(Principal principal, @Valid @RequestBody DraftRequest request) {
        return draftService.create(principal.getName(), request);
    }

    @Operation(summary = "내 임시 글 목록 (최근 저장순, 본문 제외)")
    @GetMapping
    public PageResponse<DraftSummaryResponse> findMine(
            Principal principal,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return draftService.findMine(principal.getName(), page, size);
    }

    @Operation(summary = "임시 글 보기")
    @ApiErrors({ErrorCode.DRAFT_NOT_FOUND})
    @GetMapping("/{id}")
    public DraftResponse find(Principal principal, @PathVariable Long id) {
        return draftService.find(principal.getName(), id);
    }

    @Operation(summary = "임시 글 수정")
    @ApiErrors({ErrorCode.EMPTY_DRAFT, ErrorCode.DRAFT_NOT_FOUND})
    @PutMapping("/{id}")
    public DraftResponse update(Principal principal, @PathVariable Long id,
                                @Valid @RequestBody DraftRequest request) {
        return draftService.update(principal.getName(), id, request);
    }

    @Operation(summary = "임시 글 삭제")
    @ApiErrors({ErrorCode.DRAFT_NOT_FOUND})
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal principal, @PathVariable Long id) {
        draftService.delete(principal.getName(), id);
    }

    @Operation(summary = "게시 (글 작성과 같은 확인을 거쳐 글을 만들고 임시 글을 지움)")
    @ApiErrors({ErrorCode.INVALID_BOARD, ErrorCode.INVALID_DRAFT, ErrorCode.MEMBER_SUSPENDED,
            ErrorCode.EMAIL_NOT_VERIFIED, ErrorCode.ADMIN_ONLY_BOARD, ErrorCode.DRAFT_NOT_FOUND,
            ErrorCode.POST_RATE_LIMITED})
    @PostMapping("/{id}/publish")
    @ResponseStatus(HttpStatus.CREATED)
    public PostResponse publish(Principal principal, @PathVariable Long id) {
        return draftService.publish(principal.getName(), id);
    }
}
