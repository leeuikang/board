package org.board.post.service;

import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.post.domain.Post;
import org.board.post.domain.PostLike;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.repository.PostLikeCount;
import org.board.post.repository.PostLikeRepository;
import org.board.post.repository.PostRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class PostService {

    private final PostRepository postRepository;
    private final MemberRepository memberRepository;
    private final PostLikeRepository postLikeRepository;
    private final SecurityEventLogger securityEventLogger;

    public PostService(PostRepository postRepository, MemberRepository memberRepository,
                       PostLikeRepository postLikeRepository, SecurityEventLogger securityEventLogger) {
        this.postRepository = postRepository;
        this.memberRepository = memberRepository;
        this.postLikeRepository = postLikeRepository;
        this.securityEventLogger = securityEventLogger;
    }

    @Transactional
    public PostResponse create(String email, PostCreateRequest request) {
        Member member = getMemberForUpdate(email);
        Post post = postRepository.save(new Post(request.title(), request.content(), member));
        return PostResponse.from(post, 0);
    }

    public PageResponse<PostSummaryResponse> findAll(String keyword, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        Page<Post> posts = (keyword == null || keyword.isBlank())
                ? postRepository.findAll(pageable)
                : postRepository.search(escapeLike(keyword.strip()), pageable);
        return toPageResponse(posts);
    }

    public PageResponse<PostSummaryResponse> findMine(String email, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return toPageResponse(postRepository.findByMemberEmail(email, pageable));
    }

    /** 글마다 좋아요 수를 따로 세지 않도록 현재 페이지의 글을 한 번에 집계한다. */
    private PageResponse<PostSummaryResponse> toPageResponse(Page<Post> posts) {
        List<Long> ids = posts.getContent().stream().map(Post::getId).toList();
        Map<Long, Long> likeCounts = ids.isEmpty() ? Map.of()
                : postLikeRepository.countByPostIds(ids).stream()
                        .collect(Collectors.toMap(PostLikeCount::postId, PostLikeCount::count));
        return PageResponse.from(posts.map(p -> PostSummaryResponse.from(p, likeCounts.getOrDefault(p.getId(), 0L))));
    }

    /** LIKE 와일드카드(%, _)가 검색어의 일부로 취급되도록 '!'로 이스케이프한다. */
    private static String escapeLike(String keyword) {
        return keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    public PostResponse findById(Long id) {
        Post post = getPost(id);
        return PostResponse.from(post, postLikeRepository.countByPostId(id));
    }

    @Transactional
    public PostResponse update(String email, Long id, PostUpdateRequest request) {
        Post post = getOwnedPost(email, id);
        post.update(request.title(), request.content());
        postRepository.flush(); // 응답에 갱신된 updatedAt을 담기 위해 auditing을 먼저 반영
        return PostResponse.from(post, postLikeRepository.countByPostId(id));
    }

    /** 작성자나 관리자가 지운다(docs/13). 관리자가 남의 글을 지우면 보안 로그에 남긴다. */
    @Transactional
    public void delete(String email, Long id) {
        // 잠금으로 진행 중인 수정·댓글·좋아요·신고가 끝나길 기다린 뒤, FK의 ON DELETE CASCADE로 함께 지운다
        Post post = getPostForUpdate(id);
        if (!post.isWrittenBy(email)) {
            Member admin = memberRepository.findByEmail(email)
                    .filter(Member::isAdmin)
                    .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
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
        }
    }

    /** 좋아요하지 않은 글이면 아무 일도 하지 않는다(멱등). 글을 잠가 글 삭제(좋아요 연쇄 삭제)와 겹치지 않게 한다. */
    @Transactional
    public void unlike(String email, Long id) {
        Member member = getMemberForUpdate(email);
        getPostForUpdate(id);
        postLikeRepository.deleteByPostIdAndMemberId(id, member.getId());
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
