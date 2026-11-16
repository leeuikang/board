package org.board.post.service;

import org.board.comment.repository.CommentRepository;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.post.domain.Post;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostPageResponse;
import org.board.post.dto.PostResponse;
import org.board.post.dto.PostUpdateRequest;
import org.board.post.repository.PostRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PostService {

    private final PostRepository postRepository;
    private final CommentRepository commentRepository;

    public PostService(PostRepository postRepository, CommentRepository commentRepository) {
        this.postRepository = postRepository;
        this.commentRepository = commentRepository;
    }

    @Transactional
    public PostResponse create(PostCreateRequest request) {
        Post post = postRepository.save(new Post(request.title(), request.content(), request.author()));
        return PostResponse.from(post);
    }

    public PostPageResponse findAll(int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return PostPageResponse.from(postRepository.findAll(pageable).map(PostResponse::from));
    }

    public PostResponse findById(Long id) {
        return PostResponse.from(getPost(id));
    }

    @Transactional
    public PostResponse update(Long id, PostUpdateRequest request) {
        Post post = getPost(id);
        post.update(request.title(), request.content());
        postRepository.flush(); // 응답에 갱신된 updatedAt을 담기 위해 auditing을 먼저 반영
        return PostResponse.from(post);
    }

    @Transactional
    public void delete(Long id) {
        Post post = getPost(id);
        commentRepository.deleteAllByPostId(id);
        postRepository.delete(post);
    }

    private Post getPost(Long id) {
        return postRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
    }
}
