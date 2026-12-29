package org.board.post.service;

import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.post.domain.Bookmark;
import org.board.post.domain.Post;
import org.board.post.dto.BookmarkedPostResponse;
import org.board.post.repository.BookmarkRepository;
import org.board.post.repository.PostLikeRepository;
import org.board.post.repository.PostRepository;
import org.board.post.repository.PostTagRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 스크랩(docs/18). 좋아요(07)와 같은 방식이지만 수를 두지 않고 본인만 목록을 본다. */
@Service
@Transactional(readOnly = true)
public class BookmarkService {

    private final BookmarkRepository bookmarkRepository;
    private final PostRepository postRepository;
    private final MemberRepository memberRepository;
    private final PostLikeRepository postLikeRepository;
    private final PostTagRepository postTagRepository;

    public BookmarkService(BookmarkRepository bookmarkRepository, PostRepository postRepository,
                           MemberRepository memberRepository, PostLikeRepository postLikeRepository,
                           PostTagRepository postTagRepository) {
        this.bookmarkRepository = bookmarkRepository;
        this.postRepository = postRepository;
        this.memberRepository = memberRepository;
        this.postLikeRepository = postLikeRepository;
        this.postTagRepository = postTagRepository;
    }

    /**
     * 이미 스크랩한 글이면 아무 일도 하지 않는다(멱등). 회원 → 글 순서로 잠가(docs/10) 탈퇴·글 삭제와 겹쳐도
     * 탈퇴한 회원이나 지워진 글의 스크랩이 남지 않고, 같은 회원의 동시 요청도 한 번만 저장된다.
     */
    @Transactional
    public void bookmark(String email, Long postId) {
        Member member = getMemberForUpdate(email);
        Post post = getPostForUpdate(postId);
        if (!bookmarkRepository.existsByPostIdAndMemberId(postId, member.getId())) {
            bookmarkRepository.save(new Bookmark(post, member));
        }
    }

    /** 스크랩하지 않은 글이면 아무 일도 하지 않는다(멱등). 없는 글은 404. */
    @Transactional
    public void unbookmark(String email, Long postId) {
        Member member = getMemberForUpdate(email);
        getPostForUpdate(postId);
        bookmarkRepository.deleteByPostIdAndMemberId(postId, member.getId());
    }

    /**
     * 스크랩한 최신순. 신고로 숨긴 글은 빠진다(docs/33). 내가 좋아요를 누른 글은 페이지의 글 id로
     * 많아야 한 번 더 읽는다(docs/46). 태그도 같다(docs/59).
     */
    public PageResponse<BookmarkedPostResponse> findMine(String email, int page, int size) {
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        Page<Bookmark> bookmarks = bookmarkRepository.findByMemberIdAndPostHiddenAtIsNull(member.getId(), pageable);
        List<Long> postIds = bookmarks.getContent().stream().map(b -> b.getPost().getId()).toList();
        Set<Long> liked = postIds.isEmpty() ? Set.of()
                : new HashSet<>(postLikeRepository.findLikedPostIds(email, postIds));
        Map<Long, List<String>> tags = postTagRepository.findNamesByPostIds(postIds);
        return PageResponse.from(bookmarks.map(b -> BookmarkedPostResponse.from(b,
                liked.contains(b.getPost().getId()), tags.getOrDefault(b.getPost().getId(), List.of()))));
    }

    private Member getMemberForUpdate(String email) {
        return memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private Post getPostForUpdate(Long postId) {
        return postRepository.findByIdForUpdate(postId)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
    }
}
