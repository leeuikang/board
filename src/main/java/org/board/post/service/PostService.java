package org.board.post.service;

import org.board.attachment.dto.AttachmentResponse;
import org.board.attachment.service.AttachmentService;
import org.board.audit.domain.AdminAuditAction;
import org.board.audit.service.AdminAuditLogService;
import org.board.board.domain.Board;
import org.board.board.repository.BoardRepository;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.notification.service.MentionNotifier;
import org.board.poll.dto.PollResponse;
import org.board.poll.service.PollService;
import org.board.post.domain.Post;
import org.board.post.domain.PostLike;
import org.board.post.domain.PostPeriod;
import org.board.post.domain.PostRevision;
import org.board.post.domain.PostSort;
import org.board.post.domain.PostTag;
import org.board.post.dto.MemberPostsResponse;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostRevisionResponse;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.repository.BookmarkRepository;
import org.board.post.repository.PostLikeRepository;
import org.board.post.repository.PostRepository;
import org.board.post.repository.PostRevisionRepository;
import org.board.post.repository.PostSubscriptionRepository;
import org.board.post.repository.PostTagRepository;
import org.board.post.repository.ViewerReaction;
import org.board.report.repository.PostReportRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class PostService {

    private final PostRepository postRepository;
    private final MemberRepository memberRepository;
    private final PostLikeRepository postLikeRepository;
    private final BookmarkRepository bookmarkRepository;
    private final SecurityEventLogger securityEventLogger;
    private final WriteRateLimiter writeRateLimiter;
    private final BoardRepository boardRepository;
    private final ViewCountDeduplicator viewCountDeduplicator;
    private final PostRevisionRepository postRevisionRepository;
    private final MentionNotifier mentionNotifier;
    private final AdminAuditLogService adminAuditLogService;
    private final AttachmentService attachmentService;
    private final PostReportRepository postReportRepository;
    private final PollService pollService;
    private final PostTagRepository postTagRepository;
    private final PostSubscriptionRepository postSubscriptionRepository;

    public PostService(PostRepository postRepository, MemberRepository memberRepository,
                       PostLikeRepository postLikeRepository, BookmarkRepository bookmarkRepository,
                       SecurityEventLogger securityEventLogger,
                       WriteRateLimiter writeRateLimiter, BoardRepository boardRepository,
                       ViewCountDeduplicator viewCountDeduplicator,
                       PostRevisionRepository postRevisionRepository, MentionNotifier mentionNotifier,
                       AdminAuditLogService adminAuditLogService, AttachmentService attachmentService,
                       PostReportRepository postReportRepository, PollService pollService,
                       PostTagRepository postTagRepository,
                       PostSubscriptionRepository postSubscriptionRepository) {
        this.postRepository = postRepository;
        this.memberRepository = memberRepository;
        this.postLikeRepository = postLikeRepository;
        this.bookmarkRepository = bookmarkRepository;
        this.securityEventLogger = securityEventLogger;
        this.writeRateLimiter = writeRateLimiter;
        this.boardRepository = boardRepository;
        this.viewCountDeduplicator = viewCountDeduplicator;
        this.postRevisionRepository = postRevisionRepository;
        this.mentionNotifier = mentionNotifier;
        this.adminAuditLogService = adminAuditLogService;
        this.attachmentService = attachmentService;
        this.postReportRepository = postReportRepository;
        this.pollService = pollService;
        this.postTagRepository = postTagRepository;
        this.postSubscriptionRepository = postSubscriptionRepository;
    }

    @Transactional
    public PostResponse create(String email, PostCreateRequest request) {
        pollService.validate(request.poll()); // 요청 값 오류(400)라 잠그기 전에 본다(docs/54)
        Member member = getMemberForUpdate(email);
        // 회원 → 게시판 순서로 잠근다(docs/23). 없는 게시판은 요청 값 오류라 정지·권한보다 먼저 400이다
        Board board = getBoardForShare(request.board());
        member.checkCanWrite(); // 정지 중이면 403(docs/21). 회원 행을 잠근 채라 정지와 겹쳐도 차례로 처리된다
        member.checkEmailVerified(); // 미인증이면 403(docs/29). 정지 확인 다음, 게시판 권한 앞
        checkCanWriteIn(board, member); // 정지 확인 뒤라, 정지된 일반 회원은 공지에도 "정지된 회원" 403이다
        // 회원 행을 잠근 채 확인·기록하므로 같은 회원의 동시 작성도 한도까지만 저장된다(docs/20)
        writeRateLimiter.checkAllowed(WriteRateLimiter.Target.POST, member);
        Post post = postRepository.save(new Post(request.title(), request.content(), member, board));
        mentionNotifier.notifyFromPost(post, request.mentionIds()); // 멘션 알림(docs/38)
        if (request.attachmentIds() != null) { // 회원 → 게시판 다음에 첨부를 잠근다(docs/42)
            attachmentService.replace(post, member, request.attachmentIds());
        }
        if (request.tags() != null) {
            replaceTags(post, request.tags());
        }
        PollResponse poll = pollService.create(post, request.poll());
        writeRateLimiter.record(WriteRateLimiter.Target.POST, member);
        return PostResponse.from(post, postTagRepository.findNamesByPostId(post.getId()),
                attachmentService.findByPost(post.getId()), poll);
    }

    /**
     * board가 없거나 비어 있으면 전체 게시판의 글이고, 관리자만 쓰는 게시판(공지)의 글은 빠진다(docs/23). 없는 게시판은 400.
     * 로그인했으면(viewerEmail) 차단한 회원의 글을 뺀다. 공지 게시판의 글은 차단과 무관하게 보인다(docs/30).
     * tag가 있으면 그 태그가 붙은 글만이고, 없는 태그면 빈 페이지다(docs/59).
     */
    public PageResponse<PostSummaryResponse> findAll(String viewerEmail, String boardCode, String keyword,
                                                     String tag, PostSort sort, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, sort.toSort());
        boolean hasKeyword = keyword != null && !keyword.isBlank();
        String filterTag = tag == null || tag.isBlank() ? null : PostTag.normalize(tag);
        Page<Post> posts;
        if (boardCode == null || boardCode.isBlank()) { // keyword처럼 빈 값(board=)은 조건 없음
            posts = hasKeyword ? postRepository.search(escapeLike(keyword.strip()), viewerEmail, filterTag, pageable)
                    : postRepository.findByBoardAdminOnlyFalse(viewerEmail, filterTag, pageable);
        } else {
            Board board = boardRepository.findByCode(boardCode)
                    .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_BOARD));
            // 공지 게시판의 글은 차단과 무관하게 보인다. 쿼리에 OR를 두지 않으려고 차단 조건을 끈다(docs/30)
            String filterBy = board.isAdminOnly() ? null : viewerEmail;
            posts = hasKeyword
                    ? postRepository.searchInBoard(board.getId(), escapeLike(keyword.strip()), filterBy, filterTag,
                            pageable)
                    : postRepository.findByBoardId(board.getId(), filterBy, filterTag, pageable);
        }
        return toPageResponse(posts, viewerEmail);
    }

    public PageResponse<PostSummaryResponse> findMine(String email, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return toPageResponse(postRepository.findByMemberEmail(email, pageable), email);
    }

    /**
     * 회원 글 목록(docs/27). 로그인 없이 부를 수 있다. 게시판과 무관하게 모두(공지 포함), 최신순.
     * 없는 회원은 404, 탈퇴한 회원도 404(탈퇴한 회원입니다)다. 로그인한 내가 차단한 회원이면 공지만 남는다(docs/30).
     */
    public MemberPostsResponse findByMember(String viewerEmail, Long memberId, int page, int size) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (member.isWithdrawn()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return new MemberPostsResponse(member.getNickname(),
                toPageResponse(postRepository.findByMemberId(memberId, viewerEmail, pageable), viewerEmail));
    }

    /** 팔로우한 회원의 글(docs/60), 최신순. 공지도 나오고 신고로 숨긴 글은 빠진다. 팔로우한 회원이 없으면 빈 페이지다. */
    public PageResponse<PostSummaryResponse> findByFollower(String email, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return toPageResponse(postRepository.findByFollower(email, pageable), email);
    }

    private PageResponse<PostSummaryResponse> toPageResponse(Page<Post> posts, String viewerEmail) {
        Map<Long, ViewerReaction> reactions = viewerReactions(viewerEmail, posts.getContent());
        Map<Long, List<String>> tags = tagsOf(posts.getContent());
        return PageResponse.from(posts.map(p -> toSummary(p, reactions, tags)));
    }

    private List<PostSummaryResponse> toSummaries(List<Post> posts, String viewerEmail) {
        Map<Long, ViewerReaction> reactions = viewerReactions(viewerEmail, posts);
        Map<Long, List<String>> tags = tagsOf(posts);
        return posts.stream().map(p -> toSummary(p, reactions, tags)).toList();
    }

    private static PostSummaryResponse toSummary(Post post, Map<Long, ViewerReaction> reactions,
                                                 Map<Long, List<String>> tags) {
        ViewerReaction reaction = reactions.get(post.getId());
        return PostSummaryResponse.from(post, reaction != null && reaction.liked(),
                reaction != null && reaction.bookmarked(), tags.getOrDefault(post.getId(), List.of()));
    }

    private Map<Long, List<String>> tagsOf(List<Post> posts) {
        return postTagRepository.findNamesByPostIds(posts.stream().map(Post::getId).toList());
    }

    /**
     * 이 글들에 로그인한 내가 좋아요를 눌렀는지·스크랩했는지(docs/46·50), 글 id별. 두 값을 한 쿼리로, 글 수와 무관하게
     * 많아야 한 번 읽는다. 로그인하지 않았으면 읽지 않고 비어 있어 모두 false다.
     */
    private Map<Long, ViewerReaction> viewerReactions(String viewerEmail, List<Post> posts) {
        if (viewerEmail == null || posts.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = posts.stream().map(Post::getId).toList();
        return postRepository.findViewerReactions(viewerEmail, ids).stream()
                .collect(Collectors.toMap(ViewerReaction::postId, Function.identity()));
    }

    /** LIKE 와일드카드(%, _)가 검색어의 일부로 취급되도록 '!'로 이스케이프한다. */
    static String escapeLike(String keyword) {
        return keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    /**
     * 같은 사람(로그인했으면 이메일, 아니면 IP)이 기간 안에 처음 보면 조회수를 1 올리고 올린 값을 담아 돌려준다(docs/31).
     * 작성자 본인의 조회는 세지 않는다. 올릴 때는 글 행을 쓰므로 글을 잠근 삭제·수정이 끝날 때까지 기다리고,
     * 그 사이 글이 지워졌다면 404다(docs/14). 올리지 않을 때는 잠그지 않고 읽기만 한다. 회원은 잠그지 않는다.
     */
    @Transactional
    public PostResponse findById(Long id, String viewerEmail, String clientIp) {
        String viewer = viewerEmail != null ? "m:" + viewerEmail : "ip:" + clientIp;
        Instant acquiredAt = viewCountDeduplicator.acquire(id, viewer);
        if (acquiredAt == null) {
            return toResponse(getPost(id), viewerEmail);
        }
        // 글이 없어 404이거나 롤백돼 조회수가 오르지 않았으면 기록도 되돌린다(다음 조회를 세도록)
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    viewCountDeduplicator.release(id, viewer, acquiredAt);
                }
            }
        });
        if (viewerEmail == null) {
            postRepository.incrementViewCount(id);
        } else {
            postRepository.incrementViewCountUnlessAuthor(id, viewerEmail); // 작성자 본인이면 갱신하지 않는다
        }
        return toResponse(getPost(id), viewerEmail); // 갱신이 0건이면 글이 없어 404이거나 작성자의 조회라 그대로 읽는다
    }

    /**
     * 신고로 숨긴 글(docs/33)은 작성자 본인과 관리자에게만 그대로 보이고, 다른 사람에게는 제목·본문을 가린다.
     * 관리자 여부는 숨긴 글을 남이 볼 때만 DB의 현재 역할로 읽는다(docs/13).
     * 로그인했으면 내가 좋아요·스크랩·구독했는지를 담는다. 가려도 그대로다(docs/44·61).
     */
    private PostResponse toResponse(Post post, String viewerEmail) {
        boolean canSee = !post.isHidden() || viewerEmail != null && (post.isWrittenBy(viewerEmail)
                || memberRepository.findByEmail(viewerEmail).map(Member::isAdmin).orElse(false));
        boolean liked = viewerEmail != null
                && postLikeRepository.existsByPostIdAndMemberEmail(post.getId(), viewerEmail);
        boolean bookmarked = viewerEmail != null
                && bookmarkRepository.existsByPostIdAndMemberEmail(post.getId(), viewerEmail);
        boolean subscribed = viewerEmail != null
                && postSubscriptionRepository.existsByPostIdAndMemberEmail(post.getId(), viewerEmail);
        return PostResponse.from(post, !canSee, liked, bookmarked, subscribed,
                postTagRepository.findNamesByPostId(post.getId()), attachmentService.findByPost(post.getId()),
                canSee ? pollService.findByPost(post.getId(), viewerEmail) : null);
    }

    /**
     * 제목이나 본문이 바뀌면 바뀌기 전 값을 이력으로 남긴다(docs/36). 이력을 남기는 수정만 속도 제한으로 센다.
     * 회원 → 글 순서로 잠가(docs/10) 같은 회원의 동시 수정도 한도까지만, 같은 글의 동시 수정은 차례로 이력이 남는다.
     */
    @Transactional
    public PostResponse update(String email, Long id, PostUpdateRequest request) {
        Member member = getMemberForUpdate(email);
        Post post = getOwnedPost(email, id);
        member.checkCanWrite(); // 작성자 = 요청한 본인. 정지 중이면 403(docs/21)
        checkNotReported(post); // 신고된 글은 제목·본문·게시판·첨부 모두 바꿀 수 없다(docs/42)
        // 빼거나 비우면(목록의 board=와 같게) 옮기지 않는다
        if (request.board() != null && !request.board().isBlank()
                && !request.board().equals(post.getBoard().getCode())) {
            // 글 → 게시판 순서. 게시판을 먼저 잠그고 글을 잠그는 경로는 없다(docs/23)
            Board target = getBoardForShare(request.board());
            checkCanWriteIn(target, member); // 옮길 게시판 기준. 공지로는 관리자만 옮긴다
            post.moveTo(target);
        }
        // 첨부는 바꿔도 수정 이력·속도 제한과 무관하다. 속도 제한 기록(메모리) 앞에서 400을 내도록 먼저 바꾼다(docs/42)
        if (request.attachmentIds() != null) {
            attachmentService.replace(post, member, request.attachmentIds());
        }
        if (request.tags() != null) { // 첨부처럼 수정 이력·속도 제한과 무관하다(docs/59)
            replaceTags(post, request.tags());
        }
        boolean edited = !request.title().equals(post.getTitle()) || !request.content().equals(post.getContent());
        if (edited) {
            writeRateLimiter.checkAllowed(WriteRateLimiter.Target.POST_EDIT, member);
            PostRevision revision = postRevisionRepository.save(new PostRevision(post));
            post.update(request.title(), request.content(), revision.getCreatedAt()); // editedAt = 이력 시각(docs/49)
            writeRateLimiter.record(WriteRateLimiter.Target.POST_EDIT, member);
        }
        postRepository.flush(); // 응답에 갱신된 updatedAt을 담기 위해 auditing을 먼저 반영
        // 작성자 = 요청한 본인. 내가 좋아요·스크랩했는지를 담는다(docs/44)
        return PostResponse.from(post, false, postLikeRepository.existsByPostIdAndMemberId(id, member.getId()),
                bookmarkRepository.existsByPostIdAndMemberId(id, member.getId()),
                false, // 내 글은 구독할 수 없다(docs/61)
                postTagRepository.findNamesByPostId(id), attachmentService.findByPost(id),
                pollService.findByPost(id, email));
    }

    /** 새 글이거나 글을 잠근 채로 부른다. 정리하면 같아지는 태그는 처음 것만 남긴다(docs/59). */
    private void replaceTags(Post post, List<String> tags) {
        List<String> names = tags.stream().map(PostTag::normalize).distinct().toList();
        if (names.equals(postTagRepository.findNamesByPostId(post.getId()))) {
            return;
        }
        postTagRepository.deleteByPostId(post.getId());
        postTagRepository.saveAll(names.stream().map(name -> new PostTag(post, name)).toList());
    }

    /**
     * 글 수정 이력(docs/36), 최신 수정순. 작성자 본인과 관리자(DB의 현재 역할, docs/13)만 본다. 숨긴 글(docs/33)도 같다.
     * 잠그지 않는다.
     */
    public PageResponse<PostRevisionResponse> findRevisions(String email, Long id, int page, int size) {
        Post post = getPost(id);
        if (!post.isWrittenBy(email)) {
            getAdmin(email);
        }
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return PageResponse.from(postRevisionRepository.findByPostId(id, pageable).map(PostRevisionResponse::from));
    }

    /** 작성자나 관리자가 지운다(docs/13). 관리자가 남의 글을 지우면 보안 로그에 남긴다. */
    @Transactional
    public void delete(String email, Long id) {
        // 잠금으로 진행 중인 수정·댓글·좋아요·신고가 끝나길 기다린 뒤, FK의 ON DELETE CASCADE로 함께 지운다
        Post post = getPostForUpdate(id);
        if (post.isWrittenBy(email)) {
            checkNotReported(post); // 신고가 처리될 때까지 작성자도 지우지 못한다(docs/42). 관리자는 삭제·승인으로 처리한다
        } else {
            Member admin = memberRepository.findByEmail(email)
                    .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
            if (!admin.isAdmin()) {
                throw new BusinessException(ErrorCode.FORBIDDEN);
            }
            securityEventLogger.adminDeletedPost(admin.getId(), id);
            adminAuditLogService.record(admin, AdminAuditAction.POST_DELETED, id, null);
        }
        remove(post);
    }

    /** 글을 잠근 채로 부른다. 신고 승인(docs/41)도 쓴다. 글 삭제에 정리 작업이 붙으면 여기에 둔다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void remove(Post post) {
        postRepository.delete(post);
    }

    /**
     * 고정 공지(docs/24): 고정된 글을 고정한 시각 최신순으로 size개. 게시판과 무관하다. 신고로 숨긴 글은 빠진다(docs/33).
     * 로그인 정보(viewerEmail)는 내가 좋아요를 눌렀는지에만 쓰고, 차단과는 무관하게 보인다(docs/30, 46).
     */
    public List<PostSummaryResponse> findNotices(String viewerEmail, int size) {
        PageRequest pageable = PageRequest.of(0, size, Sort.by(Sort.Direction.DESC, "pinnedAt", "id"));
        return toSummaries(postRepository.findByPinnedAtIsNotNullAndHiddenAtIsNull(pageable), viewerEmail);
    }

    /**
     * 인기 글(docs/34): 기간 안에 작성된 글을 좋아요 수 순으로 size개. 같으면 최신 글 먼저. 좋아요가 0인 글은 빠진다.
     * 로그인했으면(viewerEmail) 차단한 회원의 글을 뺀다(docs/30).
     * board가 없거나 비어 있으면 공지 게시판을 뺀 전체이고, 있으면 그 게시판만이다. 없는 게시판은 400(글 목록과 같음, docs/47).
     */
    public List<PostSummaryResponse> findPopular(String viewerEmail, String boardCode, PostPeriod period, int size) {
        PageRequest pageable = PageRequest.of(0, size, PostSort.LIKES.toSort());
        LocalDateTime since = period.since(LocalDateTime.now());
        List<Post> posts;
        if (boardCode == null || boardCode.isBlank()) {
            posts = postRepository.findPopular(since, viewerEmail, pageable);
        } else {
            Board board = boardRepository.findByCode(boardCode)
                    .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_BOARD));
            // 공지 게시판의 글은 차단과 무관하게 보인다(글 목록과 같음, docs/30)
            String filterBy = board.isAdminOnly() ? null : viewerEmail;
            posts = postRepository.findPopularInBoard(board.getId(), since, filterBy, pageable);
        }
        return toSummaries(posts, viewerEmail);
    }

    /**
     * 관리자가 글을 고정한다(docs/24). 이미 고정된 글이면 고정 시각을 그대로 두고 보안 로그도 남기지 않는다(멱등).
     * 글을 잠가 글 삭제와 겹치지 않게 한다. 삭제가 먼저 끝났으면 404다.
     */
    @Transactional
    public void pin(String adminEmail, Long id) {
        Member admin = getAdmin(adminEmail);
        getPostForUpdate(id);
        if (postRepository.pin(id, LocalDateTime.now()) > 0) {
            securityEventLogger.postPinned(admin.getId(), id);
            adminAuditLogService.record(admin, AdminAuditAction.POST_PINNED, id, null);
        }
    }

    /** 고정되지 않은 글이면 아무 일도 하지 않는다(멱등). */
    @Transactional
    public void unpin(String adminEmail, Long id) {
        Member admin = getAdmin(adminEmail);
        getPostForUpdate(id);
        if (postRepository.unpin(id) > 0) {
            securityEventLogger.postUnpinned(admin.getId(), id);
            adminAuditLogService.record(admin, AdminAuditAction.POST_UNPINNED, id, null);
        }
    }

    /** 관리자 여부는 DB의 현재 역할로 본다(docs/13). */
    private Member getAdmin(String email) {
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (!member.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return member;
    }

    /**
     * 이미 좋아요한 글이면 아무 일도 하지 않는다(멱등). 글을 잠가 같은 회원의 동시 요청도 한 번만 저장된다.
     * 신고로 숨긴 남의 글에는 누를 수 없다(404). 작성자 본인과 관리자는 된다(docs/33, 댓글과 같음 docs/37).
     */
    @Transactional
    public void like(String email, Long id) {
        Member member = getMemberForUpdate(email);
        Post post = getPostForUpdate(id);
        if (post.isHidden() && !post.getMember().getId().equals(member.getId()) && !member.isAdmin()) {
            throw new BusinessException(ErrorCode.POST_NOT_FOUND);
        }
        if (!postLikeRepository.existsByPostIdAndMemberId(id, member.getId())) {
            postLikeRepository.save(new PostLike(post, member));
            postRepository.addLikeCount(id, 1); // 글을 잠근 채라 좋아요 수가 어긋나지 않는다
        }
    }

    /** 좋아요하지 않은 글이면 아무 일도 하지 않는다(멱등). 글을 잠가 글 삭제(좋아요 연쇄 삭제)와 겹치지 않게 한다. */
    @Transactional
    public void unlike(String email, Long id) {
        Member member = getMemberForUpdate(email);
        getPostForUpdate(id);
        if (postLikeRepository.deleteByPostIdAndMemberId(id, member.getId()) > 0) {
            postRepository.addLikeCount(id, -1);
        }
    }

    /**
     * 회원을 가리키는 행을 만드는 쓰기(글 작성, 좋아요·취소)와 글 수정(속도 제한, docs/36)용. 탈퇴처럼 회원을 먼저 잠그고 글은 그다음에 잠근다(docs/10).
     * 탈퇴가 끝나길 기다린 요청은 이메일이 바뀌어 회원을 찾지 못하므로 401이 되고, 탈퇴한 회원의 데이터가 남지 않는다.
     */
    private Member getMemberForUpdate(String email) {
        return memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    /**
     * 처리되지 않은 신고(기각되지 않은 신고)가 있으면 409(docs/42). 관리자가 신고를 본 내용이 그대로 남도록 작성자의 수정·삭제를 막는다.
     * 글을 잠근 채 부르므로 신고와 겹쳐도 차례로 처리된다. 기각하면 다시 바꿀 수 있다.
     */
    private void checkNotReported(Post post) {
        if (postReportRepository.countByPostIdAndDismissedAtIsNull(post.getId()) > 0) {
            throw new BusinessException(ErrorCode.REPORTED_POST_LOCKED);
        }
    }

    /** 수정용. 글을 잠가 같은 글에 대한 수정과 삭제가 겹치지 않게 한다. 관리자도 남의 글은 고칠 수 없다(docs/13). */
    private Post getOwnedPost(String email, Long id) {
        Post post = getPostForUpdate(id);
        if (!post.isWrittenBy(email)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return post;
    }

    /** 글 작성·이동할 게시판. 공유 잠금으로 게시판 수정·삭제와 겹치지 않게 한다. 없는 게시판은 400(요청 값 오류). */
    private Board getBoardForShare(String code) {
        return boardRepository.findByCodeForShare(code)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_BOARD));
    }

    /** 관리자만 쓰는 게시판(공지)이면 관리자인지 DB의 현재 역할로 본다(docs/13). */
    private static void checkCanWriteIn(Board board, Member member) {
        if (board.isAdminOnly() && !member.isAdmin()) {
            throw new BusinessException(ErrorCode.ADMIN_ONLY_BOARD);
        }
    }

    private Post getPostForUpdate(Long id) {
        return postRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
    }

    private Post getPost(Long id) {
        return postRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
    }
}
