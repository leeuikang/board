package org.board.member.service;

import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.MemberFollow;
import org.board.member.dto.FollowedMemberResponse;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberFollowRepository;
import org.board.member.repository.MemberRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 회원 팔로우(docs/60). 글을 쓰는 일이 아니라 정지·미인증 회원도 할 수 있다. 팔로우한 회원의 글은 PostService가 읽는다. */
@Service
@Transactional(readOnly = true)
public class MemberFollowService {

    static final int MAX_FOLLOWS = 1_000;

    private final MemberFollowRepository memberFollowRepository;
    private final MemberBlockRepository memberBlockRepository;
    private final MemberRepository memberRepository;

    public MemberFollowService(MemberFollowRepository memberFollowRepository,
                               MemberBlockRepository memberBlockRepository, MemberRepository memberRepository) {
        this.memberFollowRepository = memberFollowRepository;
        this.memberBlockRepository = memberBlockRepository;
        this.memberRepository = memberRepository;
    }

    /**
     * 이미 팔로우했으면 아무 일도 하지 않는다(멱등). 팔로우하는 회원 행을 잠가 같은 회원의 동시 팔로우도 한 번만 저장되고
     * 한도를 넘지 않는다. 차단(docs/30)도 같은 행을 잠그므로 차단과 팔로우가 함께 남지 않는다. 대상 회원은 잠그지 않는다.
     * 나를 차단한 회원도 팔로우할 수 있다. 막으면 차단당한 사실이 드러난다.
     */
    @Transactional
    public void follow(String email, Long targetId) {
        Member follower = getMemberForUpdate(email);
        if (follower.getId().equals(targetId)) {
            throw new BusinessException(ErrorCode.CANNOT_FOLLOW_SELF);
        }
        Member target = getTarget(targetId);
        if (memberFollowRepository.existsByFollowerIdAndFollowedId(follower.getId(), targetId)) {
            return;
        }
        if (memberBlockRepository.existsByBlockerIdAndBlockedId(follower.getId(), targetId)) {
            throw new BusinessException(ErrorCode.CANNOT_FOLLOW_BLOCKED);
        }
        if (memberFollowRepository.countByFollowerId(follower.getId()) >= MAX_FOLLOWS) {
            throw new BusinessException(ErrorCode.FOLLOW_LIMIT_EXCEEDED);
        }
        memberFollowRepository.save(new MemberFollow(follower, target));
    }

    /** 팔로우하지 않았으면 아무 일도 하지 않는다(멱등). */
    @Transactional
    public void unfollow(String email, Long targetId) {
        Member follower = getMemberForUpdate(email);
        getTarget(targetId);
        memberFollowRepository.deleteByFollowerIdAndFollowedId(follower.getId(), targetId);
    }

    /** 최근 팔로우 순. */
    public PageResponse<FollowedMemberResponse> findMine(String email, int page, int size) {
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return PageResponse.from(
                memberFollowRepository.findByFollowerId(member.getId(), pageable).map(FollowedMemberResponse::from));
    }

    /** 탈퇴가 끝나길 기다린 요청은 이메일이 바뀌어 회원을 찾지 못하므로 401이다(docs/10). */
    private Member getMemberForUpdate(String email) {
        return memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    /** 잠그지 않고 읽는다. 없는 회원과 탈퇴한 회원은 404다(차단과 같음, docs/30). */
    private Member getTarget(Long id) {
        Member target = memberRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (target.isWithdrawn()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
        return target;
    }
}
