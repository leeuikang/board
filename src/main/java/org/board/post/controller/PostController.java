package org.board.post.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.board.global.config.ApiErrors;
import org.board.global.dto.PageResponse;
import org.board.global.exception.ErrorCode;
import org.board.post.domain.PostPeriod;
import org.board.post.domain.PostSort;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostRevisionResponse;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.service.PostService;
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
import java.util.List;

@Tag(name = "게시글")
@RestController
@RequestMapping("/api/posts")
public class PostController {

    private final PostService postService;

    public PostController(PostService postService) {
        this.postService = postService;
    }

    @Operation(summary = "게시글 작성")
    @ApiErrors({ErrorCode.INVALID_BOARD, ErrorCode.MEMBER_SUSPENDED, ErrorCode.EMAIL_NOT_VERIFIED,
            ErrorCode.ADMIN_ONLY_BOARD, ErrorCode.POST_RATE_LIMITED, ErrorCode.INVALID_ATTACHMENTS,
            ErrorCode.ATTACHMENT_LIMIT_EXCEEDED, ErrorCode.DUPLICATE_POLL_OPTION, ErrorCode.INVALID_POLL_END})
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PostResponse create(Principal principal, @Valid @RequestBody PostCreateRequest request) {
        return postService.create(principal.getName(), request);
    }

    @Operation(summary = "게시글 목록·검색 (sort: latest, likes, views, comments)",
            description = "board(게시판 코드)를 빼면 전체 게시판의 글이고, 관리자만 쓰는 게시판(공지)의 글은 빠진다. "
                    + "tag를 주면 그 태그가 붙은 글만.")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.INVALID_BOARD, ErrorCode.INVALID_SORT})
    @GetMapping
    public PageResponse<PostSummaryResponse> findAll(
            Principal principal, // 공개 요청이라 로그인하지 않았으면 null. 로그인했으면 차단한 회원의 글을 뺀다(docs/30)
            @RequestParam(required = false) @Size(max = 20, message = "20자 이하여야 합니다.") String board,
            @RequestParam(required = false) @Size(max = 50, message = "50자 이하여야 합니다.") String keyword,
            @RequestParam(required = false) @Size(max = 20, message = "20자 이하여야 합니다.") String tag,
            @RequestParam(defaultValue = "latest") String sort,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return postService.findAll(principal == null ? null : principal.getName(), board, keyword,
                tag, PostSort.from(sort), page, size);
    }

    @Operation(summary = "고정 공지 (관리자가 고정한 글, 고정한 시각 최신순)")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @GetMapping("/notices")
    public List<PostSummaryResponse> findNotices(
            Principal principal, // 공개 요청이라 로그인하지 않았으면 null. 내가 좋아요를 눌렀는지에만 쓴다(docs/46)
            @RequestParam(defaultValue = "3") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 10, message = "10 이하여야 합니다.") int size) {
        return postService.findNotices(principal == null ? null : principal.getName(), size);
    }

    @Operation(summary = "인기 글 (period: day, week, month 안에 작성된 글을 좋아요순으로)",
            description = "좋아요가 없는 글은 빠진다. board가 없으면 관리자만 쓰는 게시판(공지)을 뺀 전체, 있으면 그 게시판만.")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.INVALID_PERIOD, ErrorCode.INVALID_BOARD})
    @GetMapping("/popular")
    public List<PostSummaryResponse> findPopular(
            Principal principal, // 공개 요청이라 로그인하지 않았으면 null. 로그인했으면 차단한 회원의 글을 뺀다(docs/30)
            @RequestParam(required = false) @Size(max = 20, message = "20자 이하여야 합니다.") String board,
            @RequestParam(defaultValue = "week") String period,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 50, message = "50 이하여야 합니다.") int size) {
        return postService.findPopular(principal == null ? null : principal.getName(), board,
                PostPeriod.from(period), size);
    }

    @Operation(summary = "게시글 상세 (같은 사람이 1시간 안에 처음 보면 조회수 1 증가, 작성자 본인 제외)")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.POST_NOT_FOUND})
    @GetMapping("/{id}")
    public PostResponse findById(Principal principal, HttpServletRequest request, @PathVariable Long id) {
        // 로그인했으면 회원(이메일), 아니면 IP로 같은 사람을 가린다(docs/31). 운영은 프록시 뒤 실제 IP다(docs/12)
        return postService.findById(id, principal == null ? null : principal.getName(), request.getRemoteAddr());
    }

    @Operation(summary = "게시글 수정 (본인만, board를 주면 그 게시판으로 옮김, 제목·본문이 바뀌면 이전 내용을 이력으로 남김)",
            description = "attachmentIds를 주면 첨부를 그 목록으로 바꾸고(빈 배열이면 모두 뗌), 빼면 그대로 둔다. tags도 같다.")
    @ApiErrors({ErrorCode.INVALID_BOARD, ErrorCode.FORBIDDEN, ErrorCode.MEMBER_SUSPENDED, ErrorCode.ADMIN_ONLY_BOARD,
            ErrorCode.POST_NOT_FOUND, ErrorCode.POST_EDIT_RATE_LIMITED, ErrorCode.INVALID_ATTACHMENTS,
            ErrorCode.ATTACHMENT_LIMIT_EXCEEDED, ErrorCode.REPORTED_POST_LOCKED})
    @PutMapping("/{id}")
    public PostResponse update(Principal principal, @PathVariable Long id,
                               @Valid @RequestBody PostUpdateRequest request) {
        return postService.update(principal.getName(), id, request);
    }

    @Operation(summary = "글 수정 이력 (작성자·관리자만, 최신 수정순)",
            description = "글을 고칠 때마다 바뀌기 전 제목·본문이 남는다. editedAt은 그 내용이 다음 내용으로 바뀐 시각이다.")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.POST_NOT_FOUND})
    @GetMapping("/{id}/revisions")
    public PageResponse<PostRevisionResponse> findRevisions(
            Principal principal, @PathVariable Long id,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return postService.findRevisions(principal.getName(), id, page, size);
    }

    @Operation(summary = "좋아요")
    @ApiErrors({ErrorCode.POST_NOT_FOUND})
    @PostMapping("/{id}/likes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void like(Principal principal, @PathVariable Long id) {
        postService.like(principal.getName(), id);
    }

    @Operation(summary = "좋아요 취소")
    @ApiErrors({ErrorCode.POST_NOT_FOUND})
    @DeleteMapping("/{id}/likes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unlike(Principal principal, @PathVariable Long id) {
        postService.unlike(principal.getName(), id);
    }

    @Operation(summary = "게시글 삭제 (본인·관리자)")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.POST_NOT_FOUND, ErrorCode.REPORTED_POST_LOCKED})
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal principal, @PathVariable Long id) {
        postService.delete(principal.getName(), id);
    }
}
