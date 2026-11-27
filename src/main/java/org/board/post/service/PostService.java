package org.board.post.service;

import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.post.domain.Post;
import org.board.post.domain.PostLike;
import org.board.post.domain.PostSort;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.repository.PostLikeRepository;
import org.board.post.repository.PostRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PostService {

    private final PostRepository postRepository;
    private final MemberRepository memberRepository;
    private final PostLikeRepository postLikeRepository;
    private final SecurityEventLogger securityEventLogger;
    private final WriteRateLimiter writeRateLimiter;

    public PostService(PostRepository postRepository, MemberRepository memberRepository,
                       PostLikeRepository postLikeRepository, SecurityEventLogger securityEventLogger,
                       WriteRateLimiter writeRateLimiter) {
        this.postRepository = postRepository;
        this.memberRepository = memberRepository;
        this.postLikeRepository = postLikeRepository;
        this.securityEventLogger = securityEventLogger;
        this.writeRateLimiter = writeRateLimiter;
    }

    @Transactional
    public PostResponse create(String email, PostCreateRequest request) {
        Member member = getMemberForUpdate(email);
        member.checkCanWrite(); // 정지 중이면 403(docs/21). 회원 행을 잠근 채라 정지와 겹쳐도 차례로 처리된다
        // 회원 행을 잠근 채 확인·기록하므로 같은 회원의 동시 작성도 한도까지만 저장된다(docs/20)
        writeRateLimiter.checkAllowed(WriteRateLimiter.Target.POST, member);
        Post post = postRepository.save(new Post(request.title(), request.content(), member));
        writeRateLimiter.record(WriteRateLimiter.Target.POST, member);
        return PostResponse.from(post);
    }

    public PageResponse<PostSummaryResponse> findAll(String keyword, PostSort sort, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, sort.toSort());
        Page<Post> posts = (keyword == null || keyword.isBlank())
                ? postRepository.findAll(pageable)
                : postRepository.search(escapeLike(keyword.strip()), pageable);
        return toPageResponse(posts);
    }

    public PageResponse<PostSummaryResponse> findMine(String email, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return toPageResponse(postRepository.findByMemberEmail(email, pageable));
    }

    private PageResponse<PostSummaryResponse> toPageResponse(Page<Post> posts) {
        return PageResponse.from(posts.map(PostSummaryResponse::from));
    }

    /** LIKE 와일드카드(%, _)가 검색어의 일부로 취급되도록 '!'로 이스케이프한다. */
    private static String escapeLike(String keyword) {
        return keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    /**
     * 조회수를 1 올리고 올린 값을 담아 돌려준다. 글 행을 쓰므로 글을 잠근 삭제·수정이 끝날 때까지 기다리고,
     * 그 사이 글이 지워졌다면 갱신된 행이 없어 404다(docs/14). 회원은 잠그지 않으므로 잠금 순서와 엇갈리지 않는다.
     */
    @Transactional
    public PostResponse findById(Long id) {
        if (postRepository.incrementViewCount(id) == 0) {
            throw new BusinessException(ErrorCode.POST_NOT_FOUND);
        }
        return PostResponse.from(getPost(id));
    }

    @Transactional
    public PostResponse update(String email, Long id, PostUpdateRequest request) {
        Post post = getOwnedPost(email, id);
        post.getMember().checkCanWrite(); // 작성자 = 요청한 본인. 정지 중이면 403(docs/21)
        post.update(request.title(), request.content());
        postRepository.flush(); // 응답에 갱신된 updatedAt을 담기 위해 auditing을 먼저 반영
        return PostResponse.from(post);
    }

    /** 작성자나 관리자가 지운다(docs/13). 관리자가 남의 글을 지우면 보안 로그에 남긴다. */
    @Transactional
    public void delete(String email, Long id) {
        // 잠금으로 진행 중인 수정·댓글·좋아요·신고가 끝나길 기다린 뒤, FK의 ON DELETE CASCADE로 함께 지운다
        Post post = getPostForUpdate(id);
        if (!post.isWrittenBy(email)) {
            Member admin = memberRepository.findByEmail(email)
                    .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
            if (!admin.isAdmin()) {
                throw new BusinessException(ErrorCode.FORBIDDEN);
            }
            securityEventLogger.adminDeletedPost(admin.getId(), id);
        }
        postRepository.delete(post);
    }

    /** 이미 좋아요한 글이면 아무 일도 하지 않는다(멱등). 글을 잠가 같은 회원의 동시 요청도 한 번만 저장된다. */
    @Transactional
    public void like(String email, Long id) {
        Member member = getMemberForUpdate(email);
        Post post = getPostForUpdate(id);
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
     * 회원을 가리키는 행을 만드는 쓰기(글 작성, 좋아요·취소)용. 탈퇴처럼 회원을 먼저 잠그고 글은 그다음에 잠근다(docs/10).
     * 탈퇴가 끝나길 기다린 요청은 이메일이 바뀌어 회원을 찾지 못하므로 401이 되고, 탈퇴한 회원의 데이터가 남지 않는다.
     */
    private Member getMemberForUpdate(String email) {
        return memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    /** 수정용. 글을 잠가 같은 글에 대한 수정과 삭제가 겹치지 않게 한다. 관리자도 남의 글은 고칠 수 없다(docs/13). */
    private Post getOwnedPost(String email, Long id) {
        Post post = getPostForUpdate(id);
        if (!post.isWrittenBy(email)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return post;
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
