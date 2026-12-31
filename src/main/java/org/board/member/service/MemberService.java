package org.board.member.service;

import org.board.attachment.storage.ImageFiles;
import org.board.audit.domain.AdminAuditAction;
import org.board.audit.service.AdminAuditLogService;
import org.board.comment.repository.CommentLikeRepository;
import org.board.comment.repository.CommentRepository;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.global.exception.MemberSuspendedException;
import org.board.member.domain.Member;
import org.board.member.domain.MemberTokenType;
import org.board.member.domain.Role;
import org.board.member.dto.EmailChangeRequest;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.MemberSignUpRequest;
import org.board.member.dto.MemberSuspendRequest;
import org.board.member.dto.MemberUpdateRequest;
import org.board.member.dto.MemberWithdrawRequest;
import org.board.member.dto.PasswordChangeRequest;
import org.board.member.dto.RoleChangeRequest;
import org.board.member.dto.SuspendedMemberResponse;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberFollowRepository;
import org.board.member.repository.MemberRepository;
import org.board.member.repository.MemberTokenRepository;
import org.board.member.repository.RefreshTokenRepository;
import org.board.member.repository.SocialAccountRepository;
import org.board.message.repository.MessageRepository;
import org.board.notification.repository.NotificationRepository;
import org.board.notification.repository.NotificationSettingRepository;
import org.board.post.repository.BookmarkRepository;
import org.board.post.repository.PostDraftRepository;
import org.board.post.repository.PostLikeRepository;
import org.board.post.repository.PostRepository;
import org.board.post.repository.PostSubscriptionRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class MemberService {

    private static final int BCRYPT_MAX_BYTES = 72;

    private final MemberRepository memberRepository;
    private final PostRepository postRepository;
    private final PostLikeRepository postLikeRepository;
    private final BookmarkRepository bookmarkRepository;
    private final NotificationRepository notificationRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptService loginAttemptService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final SecurityEventLogger securityEventLogger;
    private final EmailVerificationService emailVerificationService;
    private final MemberBlockRepository memberBlockRepository;
    private final EmailChangeService emailChangeService;
    private final PostDraftRepository postDraftRepository;
    private final CommentRepository commentRepository;
    private final CommentLikeRepository commentLikeRepository;
    private final NotificationSettingRepository notificationSettingRepository;
    private final AdminAuditLogService adminAuditLogService;
    private final ImageFiles imageFiles;
    private final MessageRepository messageRepository;
    private final SocialAccountRepository socialAccountRepository;
    private final MemberTokenRepository memberTokenRepository;
    private final MemberFollowRepository memberFollowRepository;
    private final PostSubscriptionRepository postSubscriptionRepository;

    public MemberService(MemberRepository memberRepository, PostRepository postRepository,
                         PostLikeRepository postLikeRepository, BookmarkRepository bookmarkRepository,
                         NotificationRepository notificationRepository, PasswordEncoder passwordEncoder,
                         LoginAttemptService loginAttemptService, RefreshTokenRepository refreshTokenRepository,
                         SecurityEventLogger securityEventLogger,
                         EmailVerificationService emailVerificationService,
                         MemberBlockRepository memberBlockRepository,
                         EmailChangeService emailChangeService, PostDraftRepository postDraftRepository,
                         CommentRepository commentRepository, CommentLikeRepository commentLikeRepository,
                         NotificationSettingRepository notificationSettingRepository,
                         AdminAuditLogService adminAuditLogService, ImageFiles imageFiles,
                         MessageRepository messageRepository, SocialAccountRepository socialAccountRepository,
                         MemberTokenRepository memberTokenRepository,
                         MemberFollowRepository memberFollowRepository,
                         PostSubscriptionRepository postSubscriptionRepository) {
        this.memberRepository = memberRepository;
        this.postRepository = postRepository;
        this.postLikeRepository = postLikeRepository;
        this.bookmarkRepository = bookmarkRepository;
        this.notificationRepository = notificationRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginAttemptService = loginAttemptService;
        this.refreshTokenRepository = refreshTokenRepository;
        this.securityEventLogger = securityEventLogger;
        this.emailVerificationService = emailVerificationService;
        this.memberBlockRepository = memberBlockRepository;
        this.emailChangeService = emailChangeService;
        this.postDraftRepository = postDraftRepository;
        this.commentRepository = commentRepository;
        this.commentLikeRepository = commentLikeRepository;
        this.notificationSettingRepository = notificationSettingRepository;
        this.adminAuditLogService = adminAuditLogService;
        this.imageFiles = imageFiles;
        this.messageRepository = messageRepository;
        this.socialAccountRepository = socialAccountRepository;
        this.memberTokenRepository = memberTokenRepository;
        this.memberFollowRepository = memberFollowRepository;
        this.postSubscriptionRepository = postSubscriptionRepository;
    }

    @Transactional
    public MemberResponse signUp(MemberSignUpRequest request) {
        checkPasswordLength(request.password());
        String email = Member.normalizeEmail(request.email());
        if (memberRepository.existsByEmail(email)) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        checkNotWithdrawnWhileSuspended(memberRepository, email, ErrorCode.SIGN_UP_SUSPENDED);
        Member member;
        try {
            member = memberRepository.saveAndFlush(new Member(
                    email, passwordEncoder.encode(request.password()), request.nickname()));
        } catch (DataIntegrityViolationException e) { // 동시 가입으로 unique 제약에 걸린 경우
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        emailVerificationService.sendOnSignUp(member); // 메일은 커밋 뒤에 나간다(docs/29)
        return MemberResponse.from(member);
    }

    public MemberResponse findByEmail(String email) {
        return MemberResponse.from(getMember(email));
    }

    /** 보낸 필드만 바꾼다(docs/53). */
    @Transactional
    public MemberResponse updateMe(String email, MemberUpdateRequest request) {
        if (request.nickname() == null && request.bio() == null) {
            throw new BusinessException(ErrorCode.EMPTY_MEMBER_UPDATE);
        }
        Member member = getMemberForUpdate(email);
        member.checkCanWrite(); // 닉네임·자기소개는 공개로 보이므로 정지 중이면 403(docs/21)
        if (request.nickname() != null) {
            member.updateNickname(request.nickname());
        }
        if (request.bio() != null) {
            member.updateBio(request.bio());
        }
        return MemberResponse.from(member);
    }

    @Transactional
    public void changePassword(String email, PasswordChangeRequest request) {
        if (request.newPassword().getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new BusinessException(ErrorCode.NEW_PASSWORD_TOO_LONG);
        }
        Member member = getMemberForUpdate(email);
        checkCurrentPassword(member, request.currentPassword());
        member.changePassword(passwordEncoder.encode(request.newPassword()));
        // 회원을 잠근 뒤 토큰을 폐기한다(회원 → 토큰 순서, 재발급과 같음). 세션 모드는 토큰이 없어 바뀌는 행이 없다.
        refreshTokenRepository.revokeAllByMemberId(member.getId(), Instant.now());
        emailChangeService.cancelPendingLinks(member.getId()); // 요청해 둔 이메일 변경 링크도 무효(docs/32)
        memberTokenRepository.deleteByMemberIdAndType(member.getId(), MemberTokenType.SOCIAL_LINK); // 소셜 계정 연결 주소도(docs/56)
        securityEventLogger.passwordChanged(member.getId());
    }

    /**
     * 이메일 변경 요청(docs/32): 확인한 뒤 새 이메일로 링크를 보낸다. 이메일은 링크로 확인할 때 바뀐다.
     * 정지 확인을 먼저, 비밀번호를 그다음에 보아 비밀번호를 모르면 새 이메일의 가입 여부(409)를 알 수 없게 한다.
     */
    @Transactional
    public void requestEmailChange(String email, EmailChangeRequest request) {
        Member member = getMemberForUpdate(email);
        member.checkCanWrite(); // 정지 중에 이메일을 바꿔 탈퇴·재가입 제한(docs/21)을 피하지 못하게 한다
        checkCurrentPassword(member, request.password());
        String newEmail = Member.normalizeEmail(request.newEmail());
        if (newEmail.equals(member.getEmail())) {
            throw new BusinessException(ErrorCode.SAME_EMAIL);
        }
        if (memberRepository.existsByEmail(newEmail)) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        checkNotWithdrawnWhileSuspended(memberRepository, newEmail, ErrorCode.EMAIL_CHANGE_SUSPENDED);
        emailChangeService.sendLink(member, newEmail);
    }

    /**
     * 탈퇴: 본인의 좋아요·스크랩·구독은 지우고, 글·댓글은 남긴 채 작성자를 "탈퇴한 회원"으로 바꾼다.
     * 좋아요를 지우기 전에 해당 글을 잠가(00의 "동시 요청 처리") 같은 글의 삭제·다른 요청과 겹쳐도 안전하게 한다.
     */
    @Transactional
    public void withdraw(String email, MemberWithdrawRequest request) {
        Member member = getMemberForUpdate(email); // 회원을 먼저, 글은 그다음에 잠근다. 모든 경로가 이 순서를 따른다(docs/10).
        if (member.isAdmin()) { // 관리자가 0명이 되지 않도록. 관리자 해제는 DB에서 한다(docs/13)
            throw new BusinessException(ErrorCode.ADMIN_CANNOT_WITHDRAW);
        }
        checkCurrentPassword(member, request.password());
        List<Long> likedPostIds = postLikeRepository.findPostIdsByMemberId(member.getId());
        // 좋아요한 글과 좋아요한 댓글의 글(docs/37)을 합쳐 오름차순으로 잠근다. 모든 탈퇴가 같은 순서라 서로 교착하지 않는다.
        // 회원을 잠갔으므로 그 사이 이 회원의 좋아요가 새로 생기지 않는다.
        Set<Long> postIdsToLock = new TreeSet<>(likedPostIds);
        postIdsToLock.addAll(commentLikeRepository.findPostIdsByMemberId(member.getId()));
        Set<Long> likedPostIdSet = new HashSet<>(likedPostIds);
        for (Long postId : postIdsToLock) {
            // 그 사이 지워진 글이면 좋아요도 이미 지워졌으므로 줄일 것이 없다. 글을 잠근 채로 좋아요 수를 줄인다.
            if (postRepository.findByIdForUpdate(postId).isPresent() && likedPostIdSet.contains(postId)) {
                postRepository.addLikeCount(postId, -1);
            }
        }
        postLikeRepository.deleteByMemberId(member.getId());
        // 글을 모두 잠근 뒤라 남은 댓글 좋아요는 지워지지 않는다. 수를 먼저 줄이고 좋아요를 지운다.
        commentRepository.decrementLikeCountLikedBy(member.getId());
        commentLikeRepository.deleteByMemberId(member.getId());
        // 스크랩은 수를 두지 않으므로 글을 잠글 필요가 없다. 회원을 잠갔으므로 새 스크랩도 생기지 않는다(docs/18).
        bookmarkRepository.deleteByMemberId(member.getId());
        postDraftRepository.deleteByMemberId(member.getId()); // 임시 글(docs/35)
        notificationRepository.deleteByRecipientId(member.getId()); // 받은 알림만. 내가 행동해 남이 받은 알림은 둔다(docs/22)
        // 글 구독(docs/61). 글 삭제의 연쇄 삭제(테이블을 만든 순서)와 같게 알림 다음에 지워, PostgreSQL에서 글 삭제와 교착하지 않는다
        postSubscriptionRepository.deleteByMemberId(member.getId());
        notificationSettingRepository.deleteByMemberId(member.getId()); // 알림 설정(docs/39)
        memberBlockRepository.deleteAllByMemberId(member.getId()); // 내가 한 차단과 나를 대상으로 한 차단 모두(docs/30)
        // 내가 한 팔로우와 나를 대상으로 한 팔로우 모두(docs/60). id 순으로 먼저 잠가 동시 탈퇴끼리 교착하지 않는다
        memberFollowRepository.lockAllByMemberId(member.getId());
        memberFollowRepository.deleteAllByMemberId(member.getId());
        emptyMessageBoxes(member.getId()); // 상대의 쪽지함에는 "탈퇴한 회원"으로 남는다(docs/55)
        socialAccountRepository.deleteByMemberId(member.getId()); // 같은 소셜 계정으로 다시 가입할 수 있다(docs/56)
        if (member.getProfileImageName() != null) {
            imageFiles.deleteAfterCommit(List.of(member.getProfileImageName())); // 프로필 이미지(docs/53)
        }
        member.withdraw(passwordEncoder.encode(UUID.randomUUID().toString()));
        refreshTokenRepository.revokeAllByMemberId(member.getId(), Instant.now());
        securityEventLogger.withdrawn(member.getId());
    }

    /** 양쪽 쪽지함을 비운다(docs/55). 상대가 이미 지운 쪽지는 양쪽이 지운 것이 되어 행을 지운다. */
    private void emptyMessageBoxes(Long memberId) {
        messageRepository.lockAllByMemberId(memberId); // id 순으로 먼저 잠가 동시 탈퇴끼리 교착하지 않는다
        LocalDateTime now = LocalDateTime.now();
        messageRepository.emptySentBox(memberId, now);
        messageRepository.emptyReceivedBox(memberId, now);
        messageRepository.deleteDeletedByBoth(memberId);
    }

    /**
     * 관리자가 회원의 역할을 바꾼다(docs/13). 관리자는 강등할 수 없다(자기 자신 포함). 관리자끼리 서로 내리지 못하고
     * 관리자가 0명이 되지도 않는다. 첫 관리자를 만들거나 관리자를 내리는 것은 DB에서 직접 한다(README).
     */
    @Transactional
    public void changeRole(String adminEmail, RoleChangeRequest request) {
        Member admin = getMember(adminEmail);
        if (!admin.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        // 탈퇴한 회원의 이메일은 이메일 형식이 아니어서 요청 검증을 통과하지 못하므로 여기서 찾을 수 없다
        Member target = memberRepository.findByEmailForUpdate(Member.normalizeEmail(request.email()))
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (target.isAdmin() && request.role() != Role.ADMIN) {
            throw new BusinessException(ErrorCode.CANNOT_DEMOTE_ADMIN);
        }
        // 관리자는 정지할 수 없으므로 정지된 관리자도 생기지 않게 한다. 먼저 해제하고 올린다(docs/21)
        if (target.isSuspended() && request.role() == Role.ADMIN) {
            throw new BusinessException(ErrorCode.CANNOT_PROMOTE_SUSPENDED);
        }
        if (target.getRole() == request.role()) {
            return; // 바뀌는 것이 없으면 보안 로그도 남기지 않는다
        }
        target.changeRole(request.role());
        securityEventLogger.roleChanged(admin.getId(), target.getId(), request.role());
        adminAuditLogService.record(admin, AdminAuditAction.ROLE_CHANGED, target.getId(), request.role().name());
    }

    /** 관리자가 회원을 정지한다(docs/21). 관리자는 정지할 수 없다. 이미 정지 중이면 끝 시각과 사유를 새 값으로 바꾼다. */
    @Transactional
    public void suspend(String adminEmail, MemberSuspendRequest request) {
        Member admin = getAdmin(adminEmail);
        Member target = getTargetForUpdate(request.email());
        applySuspension(admin, target, request.days(), request.reason());
    }

    /**
     * 정지를 걸고 보안 로그·작업 기록에 남긴다. target은 잠근 채로 넘긴다. 신고 승인(docs/41)도 쓴다.
     * days가 null이면 영구 정지다. 정지 끝 시각을 돌려준다(영구면 null).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Instant applySuspension(Member admin, Member target, Integer days, String reason) {
        if (target.isAdmin()) {
            throw new BusinessException(ErrorCode.CANNOT_SUSPEND_ADMIN);
        }
        Instant until = days == null ? null : Instant.now().plus(Duration.ofDays(days));
        target.suspend(until, reason.strip(), admin.getId());
        securityEventLogger.memberSuspended(admin.getId(), target.getId(), until);
        adminAuditLogService.record(admin, AdminAuditAction.MEMBER_SUSPENDED, target.getId(),
                until == null ? "PERMANENT" : until.truncatedTo(ChronoUnit.SECONDS).toString());
        return until;
    }

    @Transactional
    public void unsuspend(String adminEmail, String email) {
        Member admin = getAdmin(adminEmail);
        Member target = getTargetForUpdate(email);
        if (!target.isSuspended()) {
            return; // 바뀌는 것이 없으면 보안 로그도 남기지 않는다
        }
        target.unsuspend();
        securityEventLogger.memberUnsuspended(admin.getId(), target.getId());
        adminAuditLogService.record(admin, AdminAuditAction.MEMBER_UNSUSPENDED, target.getId(), null);
    }

    /**
     * 지금 정지 중인 회원 목록(docs/26). 끝 시각이 빠른 순, 영구 정지는 맨 뒤. q가 있으면 이메일·닉네임 부분 일치.
     * 조회라 잠그지 않는다.
     */
    public PageResponse<SuspendedMemberResponse> findSuspended(String adminEmail, String q, int page, int size) {
        getAdmin(adminEmail);
        PageRequest pageable = PageRequest.of(page, size);
        Instant now = Instant.now();
        Page<Member> members = q == null || q.isBlank() ? memberRepository.findSuspended(now, pageable)
                : memberRepository.searchSuspended(now, escapeLike(q.strip()), pageable);
        return PageResponse.from(members.map(SuspendedMemberResponse::from));
    }

    /** 글 검색(PostService)과 같다: %, _, !도 글자 그대로 찾는다. */
    private static String escapeLike(String keyword) {
        return keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private Member getAdmin(String email) {
        Member admin = getMember(email);
        if (!admin.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return admin;
    }

    /** 관리자가 바꿀 대상 회원. 탈퇴한 회원은 이메일이 바뀌어 찾을 수 없다(404). */
    private Member getTargetForUpdate(String email) {
        return memberRepository.findByEmailForUpdate(Member.normalizeEmail(email))
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
    }

    private Member getMember(String email) {
        return memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    /** 회원 정보를 바꾸는 요청용. 잠금을 기다리는 동안 탈퇴했다면 이메일이 바뀌어 없는 회원(401)이 된다. */
    private Member getMemberForUpdate(String email) {
        return memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    /**
     * 정지 중에 탈퇴한 이메일은 정지가 끝날 때까지 다시 가입할 수 없고(403, docs/21) 그 이메일로 바꿀 수도 없다(docs/32).
     * 탈퇴·재가입을 반복했다면 아직 정지 중인 것 가운데 가장 늦게 끝나는 시각으로 알린다(영구 정지가 있으면 영구).
     * 이메일 변경 확인(EmailChangeService.confirm)도 다시 부른다: 요청 뒤에 그 이메일로 가입해 정지 중에 탈퇴했을 수 있다.
     */
    static void checkNotWithdrawnWhileSuspended(MemberRepository memberRepository, String email,
                                                ErrorCode errorCode) {
        Instant latest = null;
        for (Member withdrawn : memberRepository.findByWithdrawnEmailHash(Member.emailHash(email))) {
            if (!withdrawn.isSuspended()) {
                continue;
            }
            Instant until = withdrawn.getSuspendedUntil();
            if (until == null) {
                throw new MemberSuspendedException(errorCode, null);
            }
            latest = (latest == null || until.isAfter(latest)) ? until : latest;
        }
        if (latest != null) {
            throw new MemberSuspendedException(errorCode, latest);
        }
    }

    private void checkPasswordLength(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new BusinessException(ErrorCode.PASSWORD_TOO_LONG);
        }
    }

    /**
     * 72바이트를 넘는 값은 저장된 비밀번호와 같을 수 없고, BCrypt 비교에 넣으면 오류가 날 수 있어 바로 틀린 것으로 본다.
     * 탈취한 세션·토큰으로 현재 비밀번호를 대입하지 못하도록 로그인과 같은 실패 횟수를 쓴다(막힌 동안에는 맞아도 429).
     * 실패 기록은 메모리에 남으므로 이 메서드가 던진 예외로 트랜잭션이 롤백돼도 지워지지 않는다.
     * 소셜 계정 연결(docs/56)도 쓴다. member는 잠근 채로 넘긴다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void checkCurrentPassword(Member member, String rawPassword) {
        String email = member.getEmail();
        if (loginAttemptService.isLocked(email)) {
            throw new BusinessException(ErrorCode.PASSWORD_ATTEMPTS_EXCEEDED);
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES
                || !passwordEncoder.matches(rawPassword, member.getPassword())) {
            loginAttemptService.recordFailure(email);
            throw new BusinessException(ErrorCode.WRONG_PASSWORD);
        }
        loginAttemptService.reset(email);
    }
}
