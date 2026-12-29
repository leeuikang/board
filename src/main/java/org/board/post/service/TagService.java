package org.board.post.service;

import org.board.post.domain.PostTag;
import org.board.post.dto.TagResponse;
import org.board.post.repository.PostTagRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 태그 목록(docs/59). 글에 붙이고 떼는 것은 PostService가 글을 잠근 채로 한다. */
@Service
@Transactional(readOnly = true)
public class TagService {

    private final PostTagRepository postTagRepository;

    public TagService(PostTagRepository postTagRepository) {
        this.postTagRepository = postTagRepository;
    }

    /** 글이 많은 순. q가 없거나 비어 있으면 모든 태그에서, 있으면 q로 시작하는 태그에서 고른다. */
    public List<TagResponse> findAll(String q, int size) {
        String prefix = q == null ? "" : PostService.escapeLike(PostTag.normalize(q));
        return postTagRepository.findPopular(prefix, PageRequest.of(0, size));
    }
}
