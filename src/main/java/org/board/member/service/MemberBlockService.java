package org.board.member.service;

import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.MemberBlock;
import org.board.member.dto.BlockedMemberResponse;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberFollowRepository;
import org.board.member.repository.MemberRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 회원 차단(docs/30). 회원 각자의 조치라 정지·미인증 회원도 할 수 있다. */
@Service
@Transactional(readOnly = true)
public class MemberBlockService {

    /** 목록 쿼리의 차단 조건과 저장되는 행이 끝없이 늘지 않게 한다. */
    static final int MAX_BLOCKS = 1_000;

    private final MemberBlockRepository memberBlockRepository;
    private final MemberRepository memberRepository;
    private final MemberFollowRepository memberFollowRepository;

    public MemberBlockService(MemberBlockRepository memberBlockRepository, MemberRepository memberRepository,
                              MemberFollowRepository memberFollowRepository) {
        this.memberBlockRepository = memberBlockRepository;
        this.memberRepository = memberRepository;
        this.memberFollowRepository = memberFollowRepository;
    }

    /**
     * 이미 차단했으면 아무 일도 하지 않는다(멱등). 차단하는 회원 행을 잠가(회원 → 차단 행, docs/10) 같은 회원의 동시 차단도
     * 한 번만 저장되고 한도를 넘지 않는다. 대상 회원은 잠그지 않는다.
     */
    @Transactional
    public void block(String email, Long targetId) {
        Member blocker = getMemberForUpdate(email);
        if (blocker.getId().equals(targetId)) {
            throw new BusinessException(ErrorCode.CANNOT_BLOCK_SELF);
        }
        Member target = getTarget(targetId);
        if (memberBlockRepository.existsByBlockerIdAndBlockedId(blocker.getId(), targetId)) {
            return;
        }
        if (memberBlockRepository.countByBlockerId(blocker.getId()) >= MAX_BLOCKS) {
            throw new BusinessException(ErrorCode.BLOCK_LIMIT_EXCEEDED);
        }
        memberBlockRepository.save(new MemberBlock(blocker, target));
        memberFollowRepository.deleteByFollowerIdAndFollowedId(blocker.getId(), targetId); // 내 팔로우도 지운다(docs/60)
    }

    /** 차단하지 않았으면 아무 일도 하지 않는다(멱등). */
    @Transactional
    public void unblock(String email, Long targetId) {
        Member blocker = getMemberForUpdate(email);
        getTarget(targetId);
        memberBlockRepository.deleteByBlockerIdAndBlockedId(blocker.getId(), targetId);
    }

    /** 최근 차단 순. */
    public PageResponse<BlockedMemberResponse> findMine(String email, int page, int size) {
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return PageResponse.from(
                memberBlockRepository.findByBlockerId(member.getId(), pageable).map(BlockedMemberResponse::from));
    }

    /** 탈퇴가 끝나길 기다린 요청은 이메일이 바뀌어 회원을 찾지 못하므로 401이다(docs/10). */
    private Member getMemberForUpdate(String email) {
        return memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    /** 잠그지 않고 읽는다. 없는 회원은 404, 탈퇴한 회원도 404(탈퇴한 회원입니다)다(docs/27과 같음). */
    private Member getTarget(Long id) {
        Member target = memberRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (target.isWithdrawn()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
        return target;
    }
}
