package org.board.post.service;

import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.post.domain.Post;
import org.board.post.domain.PostSubscription;
import org.board.post.dto.SubscribedPostResponse;
import org.board.post.repository.PostRepository;
import org.board.post.repository.PostSubscriptionRepository;
import org.board.post.repository.PostTagRepository;
import org.board.post.repository.ViewerReaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 글 구독(docs/61). 스크랩(18)과 같은 방식이고 서로 영향을 주지 않는다. 정지·미인증 회원도 할 수 있다. */
@Service
@Transactional(readOnly = true)
public class PostSubscriptionService {

    static final int MAX_SUBSCRIPTIONS = 1_000;

    private final PostSubscriptionRepository postSubscriptionRepository;
    private final PostRepository postRepository;
    private final MemberRepository memberRepository;
    private final PostTagRepository postTagRepository;

    public PostSubscriptionService(PostSubscriptionRepository postSubscriptionRepository,
                                   PostRepository postRepository, MemberRepository memberRepository,
                                   PostTagRepository postTagRepository) {
        this.postSubscriptionRepository = postSubscriptionRepository;
        this.postRepository = postRepository;
        this.memberRepository = memberRepository;
        this.postTagRepository = postTagRepository;
    }

    /**
     * 이미 구독한 글이면 아무 일도 하지 않는다(멱등). 회원 → 글 순서로 잠가(docs/10) 탈퇴·글 삭제와 겹쳐도
     * 탈퇴한 회원이나 지워진 글의 구독이 남지 않고, 같은 회원의 동시 요청도 한 번만 저장되며 한도를 넘지 않는다.
     */
    @Transactional
    public void subscribe(String email, Long postId) {
        Member member = getMemberForUpdate(email);
        Post post = getPostForUpdate(postId);
        if (post.getMember().getId().equals(member.getId())) { // 이미 COMMENT 알림을 받는다
            throw new BusinessException(ErrorCode.CANNOT_SUBSCRIBE_OWN_POST);
        }
        if (postSubscriptionRepository.existsByPostIdAndMemberId(postId, member.getId())) {
            return;
        }
        if (postSubscriptionRepository.countByMemberId(member.getId()) >= MAX_SUBSCRIPTIONS) {
            throw new BusinessException(ErrorCode.SUBSCRIPTION_LIMIT_EXCEEDED);
        }
        postSubscriptionRepository.save(new PostSubscription(post, member));
    }

    /** 구독하지 않은 글이면 아무 일도 하지 않는다(멱등). 없는 글은 404. 이미 받은 알림은 그대로 둔다. */
    @Transactional
    public void unsubscribe(String email, Long postId) {
        Member member = getMemberForUpdate(email);
        getPostForUpdate(postId);
        postSubscriptionRepository.deleteByPostIdAndMemberId(postId, member.getId());
    }

    /** 최근 구독 순. 신고로 숨긴 글은 빠진다(docs/33). 좋아요·스크랩 여부와 태그는 글 수와 무관하게 한 번씩 읽는다. */
    public PageResponse<SubscribedPostResponse> findMine(String email, int page, int size) {
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        Page<PostSubscription> subscriptions =
                postSubscriptionRepository.findByMemberIdAndPostHiddenAtIsNull(member.getId(), pageable);
        List<Long> postIds = subscriptions.getContent().stream().map(s -> s.getPost().getId()).toList();
        Map<Long, ViewerReaction> reactions = postIds.isEmpty() ? Map.of()
                : postRepository.findViewerReactions(email, postIds).stream()
                        .collect(Collectors.toMap(ViewerReaction::postId, Function.identity()));
        Map<Long, List<String>> tags = postTagRepository.findNamesByPostIds(postIds);
        return PageResponse.from(subscriptions.map(s -> {
            Long postId = s.getPost().getId();
            ViewerReaction reaction = reactions.get(postId);
            return SubscribedPostResponse.from(s, reaction != null && reaction.liked(),
                    reaction != null && reaction.bookmarked(), tags.getOrDefault(postId, List.of()));
        }));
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
