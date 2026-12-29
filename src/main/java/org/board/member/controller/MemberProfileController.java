package org.board.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.board.global.config.ApiErrors;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.MemberProfileResponse;
import org.board.member.dto.MemberSearchResponse;
import org.board.member.dto.ProfileImageFile;
import org.board.member.dto.ProfileImageResponse;
import org.board.member.service.MemberProfileService;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;
import java.time.Duration;
import java.util.List;

/** 공개 프로필과 프로필 이미지(docs/53), 회원 검색(docs/58). */
@Tag(name = "회원")
@RestController
@RequestMapping("/api/members")
public class MemberProfileController {

    private final MemberProfileService memberProfileService;

    public MemberProfileController(MemberProfileService memberProfileService) {
        this.memberProfileService = memberProfileService;
    }

    @Operation(summary = "회원 검색 (닉네임)", description = "멘션의 mentionIds와 쪽지의 recipientId에 쓸 id를 찾는다. "
            + "닉네임이 똑같은 회원, 앞부분이 같은 회원, 나머지 순. 나와 내가 차단한 회원은 나오지 않는다.")
    @GetMapping
    public List<MemberSearchResponse> search(
            Principal principal,
            @RequestParam(required = false) @NotBlank(message = "검색어는 필수입니다.")
            @Size(max = 20, message = "20자 이하여야 합니다.") String q,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 20, message = "20 이하여야 합니다.") int size) {
        return memberProfileService.search(principal.getName(), q, size);
    }

    @Operation(summary = "회원 프로필", description = "id는 글·댓글 응답의 authorId. 없는 회원·탈퇴한 회원은 404.")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.MEMBER_NOT_FOUND, ErrorCode.MEMBER_WITHDRAWN})
    @GetMapping("/{id}")
    public MemberProfileResponse find(Principal principal, @PathVariable Long id) {
        return memberProfileService.find(id, principal == null ? null : principal.getName());
    }

    @Operation(summary = "프로필 이미지 올리기·바꾸기 (multipart의 file, JPEG·PNG·GIF·WebP 이미지)")
    @ApiErrors({ErrorCode.EMPTY_ATTACHMENT, ErrorCode.UNSUPPORTED_ATTACHMENT_TYPE, ErrorCode.MEMBER_SUSPENDED,
            ErrorCode.EMAIL_NOT_VERIFIED, ErrorCode.ATTACHMENT_TOO_LARGE, ErrorCode.ATTACHMENT_RATE_LIMITED})
    @PutMapping("/me/profile-image")
    public ProfileImageResponse changeImage(Principal principal,
                                            @RequestParam(name = "file", required = false) MultipartFile file) {
        return memberProfileService.changeImage(principal.getName(), file); // 없으면 빈 파일처럼 400
    }

    @Operation(summary = "프로필 이미지 지우기 (없어도 204)")
    @DeleteMapping("/me/profile-image")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteImage(Principal principal) {
        memberProfileService.deleteImage(principal.getName());
    }

    /** 보안 헤더는 첨부 받기(docs/42)와 같다. 이미지를 바꾸면 URL(v)도 바뀌므로 캐시해도 새 이미지가 보인다. */
    @Operation(summary = "프로필 이미지 받기", description = "주소는 응답의 profileImageUrl·authorImageUrl을 그대로 쓴다.")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @ApiErrors({ErrorCode.MEMBER_NOT_FOUND, ErrorCode.MEMBER_WITHDRAWN, ErrorCode.PROFILE_IMAGE_NOT_FOUND})
    @GetMapping("/{id}/profile-image")
    public ResponseEntity<Resource> image(@PathVariable Long id) {
        ProfileImageFile file = memberProfileService.loadImage(id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                // 관리자가 초기화한 이미지가 공용 캐시에 남지 않게 한다
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .body(file.content());
    }
}
