package org.board.post.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostPageResponse;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.service.PostService;
import org.springframework.dao.DataIntegrityViolationException;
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

@RestController
@RequestMapping("/api/posts")
public class PostController {

    private final PostService postService;

    public PostController(PostService postService) {
        this.postService = postService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PostResponse create(Principal principal, @Valid @RequestBody PostCreateRequest request) {
        return postService.create(principal.getName(), request);
    }

    @GetMapping
    public PostPageResponse findAll(
            @RequestParam(required = false) @Size(max = 50, message = "50자 이하여야 합니다.") String keyword,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.")
            @Max(value = 10_000_000, message = "10000000 이하여야 합니다.") int page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 100, message = "100 이하여야 합니다.") int size) {
        return postService.findAll(keyword, page, size);
    }

    @GetMapping("/{id}")
    public PostResponse findById(@PathVariable Long id) {
        return postService.findById(id);
    }

    @PutMapping("/{id}")
    public PostResponse update(Principal principal, @PathVariable Long id,
                               @Valid @RequestBody PostUpdateRequest request) {
        return postService.update(principal.getName(), id, request);
    }

    @PostMapping("/{id}/likes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void like(Principal principal, @PathVariable Long id) {
        try {
            postService.like(principal.getName(), id);
        } catch (DataIntegrityViolationException e) {
            // 같은 회원의 동시 요청이 먼저 저장해 unique 제약에 걸린 경우. 이미 좋아요 상태이므로 204로 끝낸다.
            // 서비스 트랜잭션 안에서 잡으면 rollback-only가 되어 커밋에서 실패하므로 트랜잭션 밖인 여기서 잡는다.
        }
    }

    @DeleteMapping("/{id}/likes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unlike(Principal principal, @PathVariable Long id) {
        postService.unlike(principal.getName(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal principal, @PathVariable Long id) {
        postService.delete(principal.getName(), id);
    }
}
