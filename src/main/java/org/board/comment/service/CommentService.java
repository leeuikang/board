package org.board.comment.service;

import org.board.audit.domain.AdminAuditAction;
import org.board.audit.service.AdminAuditLogService;
import org.board.comment.domain.Comment;
import org.board.comment.domain.CommentLike;
import org.board.comment.domain.CommentSort;
import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.dto.CommentThreadResponse;
import org.board.comment.dto.CommentUpdateRequest;
import org.board.comment.dto.MyCommentResponse;
import org.board.comment.repository.CommentLikeRepository;
import org.board.comment.repository.CommentRepository;
import org.board.comment.repository.CommentRepository.ReplyCount;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.notification.domain.Notification;
import org.board.notification.domain.NotificationType;
import org.board.notification.repository.NotificationRepository;
import org.board.notification.repository.NotificationSettingRepository;
import org.board.notification.service.MentionNotifier;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.report.repository.CommentReportRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class CommentService {

    /** 목록의 최상위 댓글마다 담는 답글 수. 나머지는 /api/comments/{id}/replies로 받는다. */
    private static final int PREVIEW_REPLIES = 3;

    private final CommentRepository commentRepository;
    private final PostRepository postRepository;
    private final CommentReportRepository commentReportRepository;
    private final MemberRepository memberRepository;
    private final SecurityEventLogger securityEventLogger;
    private final WriteRateLimiter writeRateLimiter;
    private final NotificationRepository notificationRepository;
    private final MemberBlockRepository memberBlockRepository;
    private final CommentLikeRepository commentLikeRepository;
    private final MentionNotifier mentionNotifier;
    private final NotificationSettingRepository notificationSettingRepository;
    private final AdminAuditLogService adminAuditLogService;

    public CommentService(CommentRepository commentRepository, PostRepository postRepository,
                          CommentReportRepository commentReportRepository,
                          MemberRepository memberRepository, SecurityEventLogger securityEventLogger,
                          WriteRateLimiter writeRateLimiter, NotificationRepository notificationRepository,
                          MemberBlockRepository memberBlockRepository,
                          CommentLikeRepository commentLikeRepository, MentionNotifier mentionNotifier,
                          NotificationSettingRepository notificationSettingRepository,
                          AdminAuditLogService adminAuditLogService) {
        this.commentRepository = commentRepository;
        this.postRepository = postRepository;
        this.commentReportRepository = commentReportRepository;
        this.memberRepository = memberRepository;
        this.securityEventLogger = securityEventLogger;
        this.writeRateLimiter = writeRateLimiter;
        this.notificationRepository = notificationRepository;
        this.memberBlockRepository = memberBlockRepository;
        this.commentLikeRepository = commentLikeRepository;
        this.mentionNotifier = mentionNotifier;
        this.notificationSettingRepository = notificationSettingRepository;
        this.adminAuditLogService = adminAuditLogService;
    }

    @Transactional
    public CommentResponse create(String email, Long postId, CommentCreateRequest request) {
        // 탈퇴처럼 회원을 먼저, 글은 그다음에 잠근다(docs/10). 탈퇴가 끝나길 기다렸다면 회원을 찾지 못해 401이다.
        Member member = memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        member.checkCanWrite(); // 정지 중이면 403(docs/21)
        member.checkEmailVerified(); // 미인증이면 403(docs/29). 정지 확인 다음, 한도 앞
        // 회원 행을 잠근 채 확인하고 성공한 뒤에만 기록한다(docs/20). 없는 글·잘못된 부모 댓글은 세지 않는다.
        writeRateLimiter.checkAllowed(WriteRateLimiter.Target.COMMENT, member);
        // 글을 잠가 동시에 진행되는 글 삭제와 겹치지 않게 한다
        Post post = postRepository.findByIdForUpdate(postId)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
        Comment parent = findParent(post, request.parentId());
        Comment comment = commentRepository.save(new Comment(post, request.content(), member, parent));
        postRepository.addCommentCount(post.getId(), 1); // 글을 잠근 채라 댓글 수가 어긋나지 않는다
        Long notifiedId = notify(comment, request.parentId());
        mentionNotifier.notifyFromComment(comment, request.mentionIds(), notifiedId);
        notifySubscribers(comment, post, request.mentionIds());
        writeRateLimiter.record(WriteRateLimiter.Target.COMMENT, member);
        return CommentResponse.from(comment, false); // 새 댓글이라 좋아요가 없다(docs/44)
    }

    /**
     * 최상위 댓글은 글 작성자에게, 답글은 답한 댓글의 작성자에게 알린다(docs/22). 답글에 단 답글은 최상위 댓글에
     * 붙지만 알림은 답한 답글의 작성자가 받는다. 자기 글·댓글이거나 받는 사람이 탈퇴했으면 만들지 않는다.
     * 받는 사람이 댓글 작성자를 차단했어도 만들지 않는다(docs/30). 차단 행은 잠그지 않고 읽으므로, 차단과 정확히 겹치면
     * 알림 하나가 생길 수 있다(허용). 받는 사람이 그 종류를 껐어도 만들지 않는다(docs/39, 설정도 잠그지 않고 읽는다).
     * 글을 잠근 채 같은 트랜잭션에서 만들어 글 삭제와 겹쳐도 지워진 글의 알림이 남지 않는다.
     * 알림을 받을 자리의 회원 id를 돌려준다(만들지 않았어도). 그 회원에게는 멘션 알림을 따로 보내지 않는다(docs/38).
     * 그 종류를 꺼서 만들지 않았어도 멘션으로 대신 보내지 않는다(docs/39).
     */
    private Long notify(Comment comment, Long repliedToId) {
        Member recipient = repliedToId == null ? comment.getPost().getMember()
                : getComment(repliedToId).getMember(); // findParent가 이미 읽어 추가 조회는 없다
        NotificationType type = repliedToId == null ? NotificationType.COMMENT : NotificationType.REPLY;
        if (recipient.getId().equals(comment.getMember().getId()) || recipient.isWithdrawn()
                || memberBlockRepository.existsByBlockerIdAndBlockedId(recipient.getId(), comment.getMember().getId())
                || notificationSettingRepository.existsByMemberIdAndType(recipient.getId(), type)) {
            return recipient.getId();
        }
        notificationRepository.save(new Notification(recipient, type, comment));
        return recipient.getId();
    }

    /**
     * 글 구독자에게 알린다(docs/61). 글 작성자의 COMMENT처럼 최상위 댓글만 알리고, 내용을 볼 수 없는 숨긴 글(docs/33)이면 알리지 않는다.
     * 이 댓글에서 멘션된 회원은 멘션 알림을 꺼서 받지 않았어도 빼, 한 댓글에 알림이 하나를 넘지 않는다.
     */
    private void notifySubscribers(Comment comment, Post post, List<Long> mentionIds) {
        if (comment.getParent() != null || post.isHidden()) {
            return;
        }
        notificationRepository.insertForSubscribers(comment.getId(), mentionIds == null ? List.of() : mentionIds);
    }

    /**
     * 최상위 댓글을 정한 순서(오래된 순·좋아요순, docs/48)로, 각각에 답글 수와 처음 몇 개의 답글을 담는다. 쿼리 수는 댓글 수와 무관하다.
     * 로그인했으면(viewerEmail) 차단한 회원의 댓글·답글은 자리를 남기고 가린다(docs/30).
     */
    public PageResponse<CommentThreadResponse> findAllByPost(String viewerEmail, Long postId, CommentSort sort,
                                                             int page, int size) {
        if (!postRepository.existsById(postId)) {
            throw new BusinessException(ErrorCode.POST_NOT_FOUND);
        }
        Page<Comment> tops = sort == CommentSort.LIKES
                ? commentRepository.findTopLevelByLikes(postId, PageRequest.of(page, size)) // 정렬은 쿼리에 있다
                : commentRepository.findByPostIdAndParentIsNull(postId,
                        PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "id")));
        List<Long> ids = tops.map(Comment::getId).getContent();
        Map<Long, Long> counts = new HashMap<>();
        List<Comment> previews = new ArrayList<>();
        if (!ids.isEmpty()) {
            for (ReplyCount count : commentRepository.countRepliesByParentIds(ids)) {
                counts.put(count.getParentId(), count.getCount());
            }
            List<Long> previewIds = commentRepository.findFirstReplyIdsByParentIds(ids, PREVIEW_REPLIES);
            if (!previewIds.isEmpty()) {
                previews = commentRepository.findAllWithMemberByIdIn(previewIds);
            }
        }
        List<Comment> shown = new ArrayList<>(tops.getContent());
        shown.addAll(previews);
        Set<Long> blocked = blockedAuthorIds(viewerEmail, shown);
        Predicate<Comment> canSeeHidden = hiddenVisibleTo(viewerEmail, shown);
        Set<Long> liked = likedCommentIds(viewerEmail, shown);
        Map<Long, List<CommentResponse>> repliesByParent = new HashMap<>();
        for (Comment reply : previews) {
            repliesByParent.computeIfAbsent(reply.getParent().getId(), k -> new ArrayList<>())
                    .add(CommentResponse.from(reply, blocked.contains(reply.getMember().getId()),
                            canSeeHidden.test(reply), liked.contains(reply.getId())));
        }
        return PageResponse.from(tops.map(c -> CommentThreadResponse.from(c, blocked.contains(c.getMember().getId()),
                canSeeHidden.test(c), liked.contains(c.getId()), counts.getOrDefault(c.getId(), 0L),
                repliesByParent.getOrDefault(c.getId(), List.of()))));
    }

    /** 한 댓글의 답글 전체를 오래된 순으로. 로그인했으면 차단한 회원의 답글은 가린다(docs/30). */
    public PageResponse<CommentResponse> findReplies(String viewerEmail, Long commentId, int page, int size) {
        if (!commentRepository.existsById(commentId)) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "id"));
        Page<Comment> replies = commentRepository.findByParentId(commentId, pageable);
        Set<Long> blocked = blockedAuthorIds(viewerEmail, replies.getContent());
        Predicate<Comment> canSeeHidden = hiddenVisibleTo(viewerEmail, replies.getContent());
        Set<Long> liked = likedCommentIds(viewerEmail, replies.getContent());
        return PageResponse.from(replies.map(c -> CommentResponse.from(c, blocked.contains(c.getMember().getId()),
                canSeeHidden.test(c), liked.contains(c.getId()))));
    }

    /**
     * 신고로 숨긴 댓글(docs/33)을 그대로 볼 수 있는지: 작성자 본인과 관리자만. 관리자 여부는 남의 숨긴 댓글이
     * 화면에 있을 때만 DB의 현재 역할로 한 번 읽는다(docs/13). 숨긴 댓글이 없으면 쿼리가 늘지 않는다.
     */
    private Predicate<Comment> hiddenVisibleTo(String viewerEmail, List<Comment> comments) {
        if (viewerEmail == null) {
            return c -> false;
        }
        boolean othersHidden = comments.stream()
                .anyMatch(c -> c.isHidden() && !c.isDeleted() && !c.isWrittenBy(viewerEmail));
        boolean admin = othersHidden
                && memberRepository.findByEmail(viewerEmail).map(Member::isAdmin).orElse(false);
        return c -> admin || c.isWrittenBy(viewerEmail);
    }

    /** 이 댓글들 중 로그인한 내가 좋아요를 누른 댓글의 id(docs/44). 댓글 수와 무관하게 많아야 한 번 읽는다. */
    private Set<Long> likedCommentIds(String viewerEmail, List<Comment> comments) {
        if (viewerEmail == null || comments.isEmpty()) {
            return Set.of();
        }
        List<Long> ids = comments.stream().map(Comment::getId).toList();
        return new HashSet<>(commentLikeRepository.findLikedCommentIds(viewerEmail, ids));
    }

    /** 이 댓글들의 작성자 중 로그인한 내가 차단한 회원의 id(docs/30). 차단 수와 무관하게 많아야 한 번 읽는다. */
    private Set<Long> blockedAuthorIds(String viewerEmail, List<Comment> comments) {
        if (viewerEmail == null || comments.isEmpty()) {
            return Set.of();
        }
        Set<Long> authorIds = comments.stream().map(c -> c.getMember().getId()).collect(Collectors.toSet());
        return new HashSet<>(memberBlockRepository.findBlockedIdsAmong(viewerEmail, authorIds));
    }

    public PageResponse<MyCommentResponse> findMine(String email, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return PageResponse.from(
                commentRepository.findByMemberEmailAndDeletedAtIsNull(email, pageable).map(MyCommentResponse::from));
    }

    @Transactional
    public CommentResponse update(String email, Long id, CommentUpdateRequest request) {
        Comment comment = getOwnedComment(email, id);
        comment.getMember().checkCanWrite(); // 작성자 = 요청한 본인. 정지 중이면 403(docs/21)
        checkNotReported(comment); // 신고된 댓글은 바꿀 수 없다(docs/42)
        comment.update(request.content());
        commentRepository.flush(); // 응답에 갱신된 updatedAt을 담기 위해 auditing을 먼저 반영
        return CommentResponse.from(comment, commentLikeRepository.existsByCommentIdAndMemberId(comment.getId(),
                comment.getMember().getId())); // 작성자 = 요청한 본인(docs/44)
    }

    /** 작성자나 관리자가 지운다(docs/13). 관리자가 남의 댓글을 지우면 보안 로그에 남긴다. */
    @Transactional
    public void delete(String email, Long id) {
        Comment comment = getCommentWithPostLocked(id);
        if (comment.isWrittenBy(email)) {
            checkNotReported(comment); // 신고가 처리될 때까지 작성자도 지우지 못한다(docs/42). 관리자는 삭제·승인으로 처리한다
        } else {
            Member admin = memberRepository.findByEmail(email)
                    .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
            if (!admin.isAdmin()) {
                throw new BusinessException(ErrorCode.FORBIDDEN);
            }
            securityEventLogger.adminDeletedComment(admin.getId(), id);
            adminAuditLogService.record(admin, AdminAuditAction.COMMENT_DELETED, id, null);
        }
        remove(comment);
    }

    /** 댓글이 달린 글을 잠근 채로 부른다. 신고 승인(docs/41)도 쓴다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void remove(Comment comment) {
        Long id = comment.getId();
        postRepository.addCommentCount(comment.getPost().getId(), -1); // 지우든 삭제 표시하든 세지 않는다
        if (comment.getParent() == null && commentRepository.existsByParentId(id)) {
            comment.markDeleted(); // 답글이 있으면 행은 남기고 표시만 한다(docs/15)
            // 내용이 보이지 않으므로 처리되지 않은 신고도 처리됨으로 바꾼다(docs/17)
            commentReportRepository.dismissPendingByCommentId(id, LocalDateTime.now());
            notificationRepository.deleteByCommentId(id); // 실제로 지울 때처럼 알림도 지운다(docs/22)
        } else {
            commentRepository.delete(comment);
            // 삭제 표시된 부모의 마지막 답글이면 부모도 지운다. 글을 잠근 채라 답글 작성과 겹치지 않는다(docs/15)
            Comment parent = comment.getParent();
            if (parent != null && parent.isDeleted() && !commentRepository.existsByParentId(parent.getId())) {
                commentRepository.delete(parent);
            }
        }
    }

    /**
     * 댓글 좋아요(docs/37). 이미 좋아요한 댓글이면 아무 일도 하지 않는다(멱등). 회원을 먼저, 댓글의 글을 그다음에 잠근다(docs/10).
     * 나에게 가려 보이는 댓글에는 누를 수 없다(404): 삭제 표시(docs/15), 신고로 숨김(작성자·관리자가 아닐 때, docs/33),
     * 내가 작성자를 차단함(docs/30).
     */
    @Transactional
    public void like(String email, Long id) {
        Member member = memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        Comment comment = getCommentWithPostLocked(id); // 삭제 표시된 댓글은 여기서 404
        Long authorId = comment.getMember().getId();
        boolean maskedHidden = comment.isHidden() && !authorId.equals(member.getId()) && !member.isAdmin();
        if (maskedHidden || memberBlockRepository.existsByBlockerIdAndBlockedId(member.getId(), authorId)) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        if (!commentLikeRepository.existsByCommentIdAndMemberId(id, member.getId())) {
            commentLikeRepository.save(new CommentLike(comment, member));
            commentRepository.addLikeCount(id, 1); // 글을 잠근 채라 좋아요 수가 어긋나지 않는다
        }
    }

    /**
     * 좋아요 취소(docs/37). 좋아요하지 않았어도 204(멱등). 가려진 댓글도 취소할 수 있어, 가려지기 전에 누른 좋아요를 거둘 수 있다.
     * 글을 잠가 댓글·글 삭제(좋아요 연쇄 삭제)와 겹치지 않게 한다.
     */
    @Transactional
    public void unlike(String email, Long id) {
        Member member = memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        Long postId = commentRepository.findPostIdById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
        // 잠금을 기다리는 동안 댓글이 지워졌으면 늦게 온 요청이라 404다(docs/01)
        if (postRepository.findByIdForUpdate(postId).isEmpty() || !commentRepository.existsById(id)) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        if (commentLikeRepository.deleteByCommentIdAndMemberId(id, member.getId()) > 0) {
            commentRepository.addLikeCount(id, -1);
        }
    }

    /**
     * 처리되지 않은 신고가 있으면 409(docs/42). 글의 {@code PostService.checkNotReported}와 같다.
     * 댓글이 달린 글을 잠근 채 부르므로 신고(같은 글을 잠금)와 겹쳐도 차례로 처리된다.
     */
    private void checkNotReported(Comment comment) {
        if (commentReportRepository.countByCommentIdAndDismissedAtIsNull(comment.getId()) > 0) {
            throw new BusinessException(ErrorCode.REPORTED_COMMENT_LOCKED);
        }
    }

    /** 수정용. 관리자도 남의 댓글은 고칠 수 없다(docs/13). */
    private Comment getOwnedComment(String email, Long id) {
        Comment comment = getCommentWithPostLocked(id);
        if (!comment.isWrittenBy(email)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return comment;
    }

    /**
     * 수정·삭제용. 댓글이 달린 글을 잠가 글 삭제(댓글 연쇄 삭제)와 겹치지 않게 한다.
     * 잠금을 기다리는 동안 글이 삭제됐다면 댓글도 함께 삭제된 것이다.
     */
    private Comment getCommentWithPostLocked(Long id) {
        // 글을 잠근 뒤에 댓글을 읽는다. 기다리는 동안 다른 요청이 바꾼 댓글(삭제 표시, 삭제)을 최신 상태로 본다.
        Long postId = commentRepository.findPostIdById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
        if (postRepository.findByIdForUpdate(postId).isEmpty()) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        Comment comment = getComment(id);
        if (comment.isDeleted()) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        return comment;
    }

    /**
     * 답글의 부모. 같은 글의 댓글이어야 한다. 답글에 단 답글은 그 답글의 부모(최상위 댓글)에 붙는다.
     * 글을 잠근 뒤에 읽으므로 부모의 삭제와 겹쳐도 차례로 처리된다.
     */
    private Comment findParent(Post post, Long parentId) {
        if (parentId == null) {
            return null;
        }
        Comment parent = getComment(parentId);
        if (!parent.getPost().getId().equals(post.getId())) {
            throw new BusinessException(ErrorCode.INVALID_PARENT_COMMENT);
        }
        if (parent.getParent() != null) {
            parent = parent.getParent();
        }
        if (parent.isDeleted()) {
            throw new BusinessException(ErrorCode.INVALID_PARENT_COMMENT);
        }
        return parent;
    }

    private Comment getComment(Long id) {
        return commentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
    }
}
