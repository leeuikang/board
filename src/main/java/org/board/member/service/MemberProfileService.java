package org.board.member.service;

import org.board.attachment.domain.ImageType;
import org.board.attachment.storage.AttachmentStorage;
import org.board.attachment.storage.ImageFiles;
import org.board.audit.domain.AdminAuditAction;
import org.board.audit.service.AdminAuditLogService;
import org.board.comment.repository.CommentRepository;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.dto.MemberProfileResponse;
import org.board.member.dto.MemberSearchResponse;
import org.board.member.dto.ProfileImageFile;
import org.board.member.dto.ProfileImageResponse;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberFollowRepository;
import org.board.member.repository.MemberRepository;
import org.board.post.repository.PostRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Optional;

/**
 * 공개 프로필과 프로필 이미지(docs/53), 회원 검색(docs/58). 자기소개는 닉네임처럼 {@link MemberService#updateMe}가 고친다.
 * 이미지를 바꾸는 쓰기는 회원 행을 잠가, 동시에 바꿔도 마지막 파일만 남는다.
 */
@Service
@Transactional(readOnly = true)
public class MemberProfileService {

    private final MemberRepository memberRepository;
    private final PostRepository postRepository;
    private final CommentRepository commentRepository;
    private final MemberBlockRepository memberBlockRepository;
    private final MemberFollowRepository memberFollowRepository;
    private final WriteRateLimiter writeRateLimiter;
    private final AdminAuditLogService adminAuditLogService;
    private final AttachmentStorage storage;
    private final ImageFiles imageFiles;
    private final long maxFileSize;

    public MemberProfileService(MemberRepository memberRepository, PostRepository postRepository,
                                CommentRepository commentRepository, MemberBlockRepository memberBlockRepository,
                                MemberFollowRepository memberFollowRepository,
                                WriteRateLimiter writeRateLimiter, AdminAuditLogService adminAuditLogService,
                                AttachmentStorage storage, ImageFiles imageFiles,
                                @Value("${board.profile-image.max-file-size}") DataSize maxFileSize) {
        this.memberRepository = memberRepository;
        this.postRepository = postRepository;
        this.commentRepository = commentRepository;
        this.memberBlockRepository = memberBlockRepository;
        this.memberFollowRepository = memberFollowRepository;
        this.writeRateLimiter = writeRateLimiter;
        this.adminAuditLogService = adminAuditLogService;
        this.storage = storage;
        this.imageFiles = imageFiles;
        this.maxFileSize = maxFileSize.toBytes();
    }

    /** viewerEmail은 로그인하지 않았으면 null. 차단한 회원의 프로필도 보인다(docs/30의 글 상세처럼). */
    public MemberProfileResponse find(Long id, String viewerEmail) {
        Member member = checkNotWithdrawn(memberRepository.findById(id));
        boolean blocked = viewerEmail != null
                && !memberBlockRepository.findBlockedIdsAmong(viewerEmail, List.of(id)).isEmpty();
        boolean followed = viewerEmail != null
                && memberFollowRepository.existsByFollowerEmailAndFollowedId(viewerEmail, id);
        return MemberProfileResponse.from(member, postRepository.countVisibleByMemberId(id),
                commentRepository.countVisibleByMemberId(id), memberFollowRepository.countByFollowedId(id), blocked,
                followed);
    }

    /** 닉네임으로 회원을 찾는다(docs/58). 멘션·쪽지에 쓸 id를 얻는 자동완성용이라 앞의 size명만 준다. */
    public List<MemberSearchResponse> search(String viewerEmail, String q, int size) {
        String nickname = q.strip();
        // 글 검색(PostService)과 같다: %, _, !도 글자 그대로 찾는다
        String escaped = nickname.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return memberRepository.searchByNickname(nickname, escaped, viewerEmail, PageRequest.of(0, size)).stream()
                .map(MemberSearchResponse::from).toList();
    }

    /** 파일 확인(400·413) → 정지·인증(403) → 올리기 한도(429, 첨부와 합쳐 셈) 순서는 첨부 올리기(docs/42)와 같다. */
    @Transactional
    public ProfileImageResponse changeImage(String email, MultipartFile file) {
        ImageType type = imageFiles.check(file, maxFileSize);
        Member member = getMemberForUpdate(email);
        member.checkCanWrite();
        member.checkEmailVerified();
        writeRateLimiter.checkAllowed(WriteRateLimiter.Target.ATTACHMENT, member);

        deleteImageFile(member);
        member.changeProfileImage(imageFiles.store(file), type.getContentType());
        writeRateLimiter.record(WriteRateLimiter.Target.ATTACHMENT, member);
        return new ProfileImageResponse(member.getProfileImageUrl());
    }

    /** 이미지가 없어도 된다(멱등). 자기 글 삭제처럼 정지 중에도 된다(docs/21). */
    @Transactional
    public void deleteImage(String email) {
        Member member = getMemberForUpdate(email);
        deleteImageFile(member);
        member.removeProfileImage();
    }

    public ProfileImageFile loadImage(Long id) {
        Member member = checkNotWithdrawn(memberRepository.findById(id));
        if (member.getProfileImageName() == null) {
            throw new BusinessException(ErrorCode.PROFILE_IMAGE_NOT_FOUND);
        }
        Resource content = storage.load(member.getProfileImageName());
        if (!content.exists()) { // 읽은 직후 이미지를 바꾼 요청이 이전 파일을 지운 경우
            throw new BusinessException(ErrorCode.PROFILE_IMAGE_NOT_FOUND);
        }
        return new ProfileImageFile(member.getProfileImageType(), content);
    }

    /** 관리자가 부적절한 자기소개와 이미지를 함께 지운다. 닉네임은 그대로다. 지울 것이 없으면 작업 기록도 남기지 않는다. */
    @Transactional
    public void reset(String adminEmail, Long id) {
        // 대상을 먼저 잠가 읽는다. 자기 프로필이면 관리자를 먼저 읽을 때 잠그기 전 값이 남아, 그 사이 바뀐 이미지 파일을 놓친다
        Optional<Member> locked = memberRepository.findByIdForUpdate(id);
        Member admin = memberRepository.findByEmail(adminEmail)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (!admin.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        Member target = checkNotWithdrawn(locked);
        if (target.getBio() == null && target.getProfileImageName() == null) {
            return;
        }
        deleteImageFile(target);
        target.removeProfileImage();
        target.updateBio(null);
        adminAuditLogService.record(admin, AdminAuditAction.PROFILE_RESET, target.getId(), null);
    }

    private void deleteImageFile(Member member) {
        if (member.getProfileImageName() != null) {
            imageFiles.deleteAfterCommit(List.of(member.getProfileImageName()));
        }
    }

    private static Member checkNotWithdrawn(Optional<Member> found) {
        Member member = found.orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (member.isWithdrawn()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
        return member;
    }

    /** 잠금을 기다리는 동안 탈퇴했다면 이메일이 바뀌어 없는 회원(401)이 된다. */
    private Member getMemberForUpdate(String email) {
        return memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }
}
