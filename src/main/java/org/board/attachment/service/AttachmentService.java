package org.board.attachment.service;

import org.board.attachment.domain.Attachment;
import org.board.attachment.domain.ImageType;
import org.board.attachment.dto.AttachmentFile;
import org.board.attachment.dto.AttachmentResponse;
import org.board.attachment.dto.UnattachedFileResponse;
import org.board.attachment.repository.AttachmentRepository;
import org.board.attachment.storage.AttachmentStorage;
import org.board.attachment.storage.ImageFiles;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.WriteRateLimiter;
import org.board.post.domain.Post;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** 이미지 첨부(docs/42): 올리기, 받기, 글에 붙이기, 붙지 않은 파일 목록·지우기(docs/52), 고아 파일 정리. */
@Service
@Transactional(readOnly = true)
public class AttachmentService {

    private static final Logger log = LoggerFactory.getLogger(AttachmentService.class);

    private static final int MAX_ORIGINAL_NAME_LENGTH = 255;

    private final AttachmentRepository attachmentRepository;
    private final MemberRepository memberRepository;
    private final WriteRateLimiter writeRateLimiter;
    private final AttachmentStorage storage;
    private final ImageFiles imageFiles;
    private final long maxFileSize;
    private final int maxPerPost;
    private final int maxUnattached;
    private final Duration orphanTtl;

    public AttachmentService(AttachmentRepository attachmentRepository, MemberRepository memberRepository,
                             WriteRateLimiter writeRateLimiter, AttachmentStorage storage,
                             ImageFiles imageFiles,
                             @Value("${board.attachment.max-file-size}") DataSize maxFileSize,
                             @Value("${board.attachment.max-per-post}") int maxPerPost,
                             @Value("${board.attachment.max-unattached}") int maxUnattached,
                             @Value("${board.attachment.orphan-ttl}") Duration orphanTtl) {
        this.attachmentRepository = attachmentRepository;
        this.memberRepository = memberRepository;
        this.writeRateLimiter = writeRateLimiter;
        this.storage = storage;
        this.imageFiles = imageFiles;
        this.maxFileSize = maxFileSize.toBytes();
        this.maxPerPost = maxPerPost;
        this.maxUnattached = maxUnattached;
        this.orphanTtl = orphanTtl;
    }

    /**
     * 파일을 확인하고(빈 파일·크기·형식) 회원을 잠근 뒤 정지·인증·한도·붙지 않은 파일 수를 확인한다(글 작성과 같은 순서, docs/20·21·29·43).
     * 디스크에 쓴 다음 행을 넣고, 트랜잭션이 커밋되지 않으면 쓴 파일을 바로 지운다.
     */
    @Transactional
    public AttachmentResponse upload(String email, MultipartFile file) {
        ImageType type = imageFiles.check(file, maxFileSize);

        Member member = memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        member.checkCanWrite();
        member.checkEmailVerified();
        writeRateLimiter.checkAllowed(WriteRateLimiter.Target.ATTACHMENT, member);
        checkUnattachedLimit(member);

        String storedName = imageFiles.store(file);
        Attachment attachment = attachmentRepository.save(new Attachment(member, storedName,
                originalName(file.getOriginalFilename()), type.getContentType(), file.getSize()));
        writeRateLimiter.record(WriteRateLimiter.Target.ATTACHMENT, member);
        return AttachmentResponse.from(attachment);
    }

    /**
     * 글에 붙은 파일은 그 글을 볼 수 있는 사람이, 붙지 않은 파일은 올린 회원만 받는다. 신고로 숨긴 글(docs/33)의 파일은
     * 작성자·관리자(DB의 현재 역할)만 받는다. 볼 수 없으면 있는지도 알리지 않고 404다. 잠그지 않는다.
     */
    public AttachmentFile download(Long id, String viewerEmail) {
        Attachment attachment = attachmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.ATTACHMENT_NOT_FOUND));
        Post post = attachment.getPost();
        boolean canSee;
        if (post == null) {
            canSee = viewerEmail != null && attachment.getUploader().getEmail().equals(viewerEmail);
        } else {
            canSee = !post.isHidden() || viewerEmail != null && (post.isWrittenBy(viewerEmail)
                    || memberRepository.findByEmail(viewerEmail).map(Member::isAdmin).orElse(false));
        }
        if (!canSee) {
            throw new BusinessException(ErrorCode.ATTACHMENT_NOT_FOUND);
        }
        Resource content = storage.load(attachment.getStoredName());
        if (!content.exists()) { // 정리 작업이 행을 지운 커밋 직후 등, 파일이 먼저 사라진 경우
            throw new BusinessException(ErrorCode.ATTACHMENT_NOT_FOUND);
        }
        return new AttachmentFile(attachment.getOriginalName(), attachment.getContentType(), attachment.getSize(),
                content);
    }

    /** 글 상세에 담을 첨부, 올린 순. */
    public List<AttachmentResponse> findByPost(Long postId) {
        return attachmentRepository.findByPostIdOrderByIdAsc(postId).stream().map(AttachmentResponse::from).toList();
    }

    /**
     * 글의 첨부를 ids로 바꾼다(글 작성은 빈 글에 붙인다). 빠진 파일은 떼어져 고아 파일 정리 대상이 된다.
     * 회원 → 글 잠금 안에서 부르고, 붙일 파일 행을 쓰기 잠금으로 읽는다(회원 → 글 → 첨부).
     * 파일은 member가 올렸고 다른 글에 붙지 않아야 한다. 아니면 400(남의 파일인지 따로 알리지 않는다).
     * 같은 회원의 요청은 회원 잠금으로 차례로 처리되므로, 같은 파일을 두 글에 동시에 붙여도 한쪽만 성공한다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void replace(Post post, Member member, List<Long> ids) {
        Set<Long> wanted = Set.copyOf(ids);
        if (wanted.size() > maxPerPost) {
            throw new BusinessException(ErrorCode.ATTACHMENT_LIMIT_EXCEEDED);
        }
        List<Attachment> attaching = wanted.isEmpty() ? List.of() : attachmentRepository.findAllByIdForUpdate(wanted);
        boolean allUsable = attaching.size() == wanted.size() && attaching.stream()
                .allMatch(a -> a.isUploadedBy(member.getId())
                        && (a.getPost() == null || a.getPost().getId().equals(post.getId())));
        if (!allUsable) {
            throw new BusinessException(ErrorCode.INVALID_ATTACHMENTS);
        }
        attachmentRepository.findByPostIdOrderByIdAsc(post.getId()).stream()
                .filter(a -> !wanted.contains(a.getId()))
                .forEach(Attachment::detach);
        attaching.forEach(a -> a.attachTo(post));
    }

    /** 글에 붙지 않은 내 파일(떼어진 파일 포함), 최신순(docs/52). 한도(docs/43)가 세는 파일과 같다. */
    public PageResponse<UnattachedFileResponse> findMyUnattached(String email, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return PageResponse.from(attachmentRepository.findByUploaderEmailAndPostIsNull(email, pageable)
                .map(UnattachedFileResponse::from));
    }

    /**
     * 올린 회원이 글에 붙지 않은 파일을 지운다(docs/52). 첨부 행만 잠근 뒤 확인하므로, 붙이기가 먼저면 409이고 지우기가
     * 먼저면 붙이기가 400이다. 남의 파일은 관리자에게도 없는 파일과 같은 404다. 정지 중에도 된다(docs/21의 자기 글 삭제처럼).
     */
    @Transactional
    public void delete(String email, Long id) {
        Attachment attachment = attachmentRepository.findAllByIdForUpdate(List.of(id)).stream()
                .filter(a -> a.getUploader().getEmail().equals(email))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.ATTACHMENT_NOT_FOUND));
        if (attachment.getPost() != null) {
            throw new BusinessException(ErrorCode.ATTACHMENT_IN_USE);
        }
        attachmentRepository.delete(attachment);
        imageFiles.deleteAfterCommit(List.of(attachment.getStoredName()));
    }

    /** 매시간, 글에 붙지 않은 채 orphan-ttl이 지난 파일을 지운다. 서버가 여러 대여도 행을 잠그고 지워 결과가 같다. */
    @Scheduled(cron = "${board.attachment.cleanup-cron}")
    @Transactional
    public void deleteOrphans() {
        deleteOrphans(LocalDateTime.now());
    }

    /**
     * 행을 지우고, 커밋된 뒤에 디스크 파일을 지운다.
     */
    @Transactional
    public int deleteOrphans(LocalDateTime now) {
        List<Attachment> orphans = attachmentRepository.findOrphansForUpdate(now.minus(orphanTtl));
        if (orphans.isEmpty()) {
            return 0;
        }
        attachmentRepository.deleteAllInBatch(orphans);
        imageFiles.deleteAfterCommit(orphans.stream().map(Attachment::getStoredName).toList());
        log.info("글에 붙지 않은 채 {} 지난 첨부 파일 {}개를 지웠습니다.", orphanTtl, orphans.size());
        return orphans.size();
    }

    /**
     * 붙지 않은 파일(떼어진 파일 포함)이 한도만큼 있으면 409(docs/43). 회원 잠금 안에서 세므로 동시에 올려도 한도를 넘지 않는다.
     * 관리자는 속도 제한(docs/20)처럼 제외한다.
     */
    private void checkUnattachedLimit(Member member) {
        if (!member.isAdmin() && attachmentRepository.countByUploaderIdAndPostIsNull(member.getId()) >= maxUnattached) {
            throw new BusinessException(ErrorCode.UNATTACHED_LIMIT_EXCEEDED);
        }
    }

    /**
     * DB에만 둔다. 제어 문자(PostgreSQL은 NUL을 받지 않음)는 '_'로 바꾸고, 없으면 "file", 길면 255자로 자른다
     * (서로게이트 쌍을 가르지 않게).
     */
    private static String originalName(String rawName) {
        String name = rawName == null ? null : rawName.replaceAll("\\p{Cntrl}", "_");
        if (name == null || name.isBlank()) {
            return "file";
        }
        if (name.length() <= MAX_ORIGINAL_NAME_LENGTH) {
            return name;
        }
        int end = Character.isHighSurrogate(name.charAt(MAX_ORIGINAL_NAME_LENGTH - 1))
                ? MAX_ORIGINAL_NAME_LENGTH - 1 : MAX_ORIGINAL_NAME_LENGTH;
        return name.substring(0, end);
    }
}
