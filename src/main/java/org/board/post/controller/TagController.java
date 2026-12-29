package org.board.post.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.board.post.dto.TagResponse;
import org.board.post.service.TagService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "게시글")
@RestController
@RequestMapping("/api/tags")
public class TagController {

    private final TagService tagService;

    public TagController(TagService tagService) {
        this.tagService = tagService;
    }

    @Operation(summary = "태그 목록 (글이 많은 순)",
            description = "q를 주면 q로 시작하는 태그만. 관리자만 쓰는 게시판(공지)의 글은 세지 않는다.")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @GetMapping
    public List<TagResponse> findAll(
            @RequestParam(required = false) @Size(max = 20, message = "20자 이하여야 합니다.") String q,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 20, message = "20 이하여야 합니다.") int size) {
        return tagService.findAll(q, size);
    }
}
