package org.board.post.service;

import org.board.comment.repository.CommentRepository;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.post.domain.Post;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostPageResponse;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostUpdateRequest;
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
    private final CommentRepository commentRepository;
    private final MemberRepository memberRepository;

    public PostService(PostRepository postRepository, CommentRepository commentRepository,
                       MemberRepository memberRepository) {
        this.postRepository = postRepository;
        this.commentRepository = commentRepository;
        this.memberRepository = memberRepository;
    }

    @Transactional
    public PostResponse create(String email, PostCreateRequest request) {
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        Post post = postRepository.save(new Post(request.title(), request.content(), member));
        return PostResponse.from(post);
    }

    public PostPageResponse findAll(String keyword, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        Page<Post> posts = (keyword == null || keyword.isBlank())
                ? postRepository.findAll(pageable)
                : postRepository.search(escapeLike(keyword.strip()), pageable);
        return PostPageResponse.from(posts.map(PostResponse::from));
    }

    public PostPageResponse findMine(String email, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return PostPageResponse.from(postRepository.findByMemberEmail(email, pageable).map(PostResponse::from));
    }

    /** LIKE 와일드카드(%, _)가 검색어의 일부로 취급되도록 '!'로 이스케이프한다. */
    private static String escapeLike(String keyword) {
        return keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    public PostResponse findById(Long id) {
        return PostResponse.from(getPost(id));
    }

    @Transactional
    public PostResponse update(String email, Long id, PostUpdateRequest request) {
        Post post = getOwnedPost(email, id);
        post.update(request.title(), request.content());
        postRepository.flush(); // 응답에 갱신된 updatedAt을 담기 위해 auditing을 먼저 반영
        return PostResponse.from(post);
    }

    @Transactional
    public void delete(String email, Long id) {
        Post post = getOwnedPost(email, id);
        commentRepository.deleteAllByPostId(id);
        postRepository.delete(post);
    }

    private Post getOwnedPost(String email, Long id) {
        Post post = getPost(id);
        if (!post.isWrittenBy(email)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return post;
    }

    private Post getPost(Long id) {
        return postRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
    }
}
