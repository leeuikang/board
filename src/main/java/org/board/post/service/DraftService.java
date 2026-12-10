package org.board.post.service;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.global.exception.InvalidDraftException;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.post.domain.PostDraft;
import org.board.post.dto.DraftRequest;
import org.board.post.dto.DraftResponse;
import org.board.post.dto.DraftSummaryResponse;
import org.board.post.dto.PostCreateRequest;
import org.board.post.dto.PostResponse;
import org.board.post.repository.PostDraftRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;

/**
 * 임시 저장(docs/35). 쓰기는 모두 회원을 먼저 잠근다(docs/10): 같은 회원의 동시 저장도 개수 한도를 넘지 않고,
 * 탈퇴(임시 글을 지움)와 겹치면 차례로 처리되어 401이 된다. 임시 글은 본인만 다루므로 회원 잠금으로 충분해 따로 잠그지 않는다.
 * 정지·미인증 회원도 저장할 수 있고, 게시할 때 글 작성과 같게 403이다.
 */
@Service
@Transactional(readOnly = true)
public class DraftService {

    static final int MAX_DRAFTS = 20;

    private final PostDraftRepository draftRepository;
    private final MemberRepository memberRepository;
    private final PostService postService;
    private final Validator validator;

    public DraftService(PostDraftRepository draftRepository, MemberRepository memberRepository,
                        PostService postService, Validator validator) {
        this.draftRepository = draftRepository;
        this.memberRepository = memberRepository;
        this.postService = postService;
        this.validator = validator;
    }

    @Transactional
    public DraftResponse create(String email, DraftRequest request) {
        Member member = getMemberForUpdate(email);
        checkNotEmpty(request);
        if (draftRepository.countByMemberId(member.getId()) >= MAX_DRAFTS) {
            throw new BusinessException(ErrorCode.DRAFT_LIMIT_EXCEEDED);
        }
        PostDraft draft = draftRepository.save(
                new PostDraft(member, request.board(), request.title(), request.content()));
        return DraftResponse.from(draft);
    }

    /** 최근 저장순(같으면 id 큰 순). 본문은 뺀다. */
    public PageResponse<DraftSummaryResponse> findMine(String email, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "updatedAt", "id"));
        return PageResponse.from(draftRepository.findByMemberEmail(email, pageable).map(DraftSummaryResponse::from));
    }

    public DraftResponse find(String email, Long id) {
        return DraftResponse.from(getOwnedDraft(email, id));
    }

    @Transactional
    public DraftResponse update(String email, Long id, DraftRequest request) {
        getMemberForUpdate(email);
        checkNotEmpty(request);
        PostDraft draft = getOwnedDraft(email, id);
        draft.update(request.board(), request.title(), request.content());
        draftRepository.flush(); // 응답에 갱신된 updatedAt을 담기 위해 auditing을 먼저 반영
        return DraftResponse.from(draft);
    }

    @Transactional
    public void delete(String email, Long id) {
        getMemberForUpdate(email);
        draftRepository.delete(getOwnedDraft(email, id));
    }

    /**
     * 임시 글을 글 작성과 같은 확인(입력값 → 게시판 → 정지 → 미인증 → 공지 권한 → 작성 속도 제한)을 거쳐 게시하고 지운다.
     * 실패하면 롤백되어 임시 글이 남는다. 잠금은 회원 → 게시판(글 작성, docs/23) 순서다.
     */
    @Transactional
    public PostResponse publish(String email, Long id) {
        getMemberForUpdate(email);
        PostDraft draft = getOwnedDraft(email, id);
        PostCreateRequest request = new PostCreateRequest(draft.getBoardCode(), draft.getTitle(), draft.getContent());
        validate(request);
        PostResponse post = postService.create(email, request); // 같은 회원 행을 다시 잠그지만 같은 트랜잭션이라 기다리지 않는다
        draftRepository.delete(draft);
        return post;
    }

    /** 요청 값 검증(@Valid)과 같은 메시지를 같은 규칙(필드 이름순 첫 오류)으로 고른다. */
    private void validate(PostCreateRequest request) {
        validator.validate(request).stream()
                .min(Comparator.comparing((ConstraintViolation<PostCreateRequest> v) -> v.getPropertyPath().toString()))
                .ifPresent(v -> {
                    throw new InvalidDraftException(v.getPropertyPath().toString(), v.getMessage());
                });
    }

    private static void checkNotEmpty(DraftRequest request) {
        if (isBlank(request.title()) && isBlank(request.content())) {
            throw new BusinessException(ErrorCode.EMPTY_DRAFT);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private PostDraft getOwnedDraft(String email, Long id) {
        return draftRepository.findByIdAndMemberEmail(id, email)
                .orElseThrow(() -> new BusinessException(ErrorCode.DRAFT_NOT_FOUND));
    }

    private Member getMemberForUpdate(String email) {
        return memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }
}
