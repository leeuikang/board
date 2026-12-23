package org.board.attachment.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.board.attachment.dto.AttachmentFile;
import org.board.attachment.dto.AttachmentResponse;
import org.board.attachment.service.AttachmentService;
import org.board.global.config.ApiErrors;
import org.board.global.exception.ErrorCode;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Duration;

@Tag(name = "첨부")
@RestController
@RequestMapping("/api/attachments")
public class AttachmentController {

    private final AttachmentService attachmentService;

    public AttachmentController(AttachmentService attachmentService) {
        this.attachmentService = attachmentService;
    }

    @Operation(summary = "파일 올리기 (multipart의 file, JPEG·PNG·GIF·WebP 이미지)",
            description = "올린 파일은 글 작성·수정의 attachmentIds로 붙인다. 일정 시간(기본 24시간) 안에 붙이지 않으면 지워진다. "
                    + "붙지 않은 파일은 회원마다 정해진 개수(기본 20개)까지 둘 수 있다.")
    @ApiErrors({ErrorCode.EMPTY_ATTACHMENT, ErrorCode.UNSUPPORTED_ATTACHMENT_TYPE, ErrorCode.MEMBER_SUSPENDED,
            ErrorCode.EMAIL_NOT_VERIFIED, ErrorCode.ATTACHMENT_TOO_LARGE, ErrorCode.UNATTACHED_LIMIT_EXCEEDED,
            ErrorCode.ATTACHMENT_RATE_LIMITED})
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AttachmentResponse upload(Principal principal,
                                     @RequestParam(name = "file", required = false) MultipartFile file) {
        return attachmentService.upload(principal.getName(), file); // 없으면 빈 파일처럼 400
    }

    /**
     * 올릴 때 확인한 형식으로만 주고(nosniff), CSP로 응답 안의 스크립트 실행을 막는다. 원래 이름은 Content-Disposition에 RFC 5987로 인코딩한다.
     * 볼 수 있는 사람이 바뀔 수 있어(글 숨김) 공용 캐시에는 두지 않는다.
     */
    @Operation(summary = "파일 받기 (글을 볼 수 있는 사람, 붙지 않은 파일은 올린 회원만)")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.ATTACHMENT_NOT_FOUND})
    @GetMapping("/{id}")
    public ResponseEntity<Resource> download(Principal principal, @PathVariable Long id) {
        AttachmentFile file = attachmentService.download(id, principal == null ? null : principal.getName());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.size())
                .header("X-Content-Type-Options", "nosniff")
                // 폴리글랏 파일(이미지 헤더 + HTML)이 문서로 열려도 스크립트가 돌지 않고 같은 출처에서 격리된다
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename(file.originalName(), StandardCharsets.UTF_8).build().toString())
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .body(file.content());
    }

    @Operation(summary = "붙지 않은 파일 지우기 (올린 회원만, 글에 붙은 파일은 글에서 먼저 빼야 한다)")
    @ApiErrors({ErrorCode.ATTACHMENT_NOT_FOUND, ErrorCode.ATTACHMENT_IN_USE})
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal principal, @PathVariable Long id) {
        attachmentService.delete(principal.getName(), id);
    }
}
