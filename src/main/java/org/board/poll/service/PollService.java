package org.board.poll.service;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.poll.domain.Poll;
import org.board.poll.domain.PollOption;
import org.board.poll.domain.PollVote;
import org.board.poll.dto.PollCreateRequest;
import org.board.poll.dto.PollResponse;
import org.board.poll.dto.PollVoteRequest;
import org.board.poll.repository.PollOptionRepository;
import org.board.poll.repository.PollRepository;
import org.board.poll.repository.PollVoteRepository;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 글에 붙인 투표(docs/54). 투표·취소는 좋아요처럼 회원 → 글 순서로 잠그고, 마감 확인과 수 갱신을 글 잠금 안에서 한다.
 */
@Service
@Transactional(readOnly = true)
public class PollService {

    static final Duration MIN_OPEN = Duration.ofMinutes(10);
    static final Duration MAX_OPEN = Duration.ofDays(365);

    private final PollRepository pollRepository;
    private final PollOptionRepository pollOptionRepository;
    private final PollVoteRepository pollVoteRepository;
    private final PostRepository postRepository;
    private final MemberRepository memberRepository;

    public PollService(PollRepository pollRepository, PollOptionRepository pollOptionRepository,
                       PollVoteRepository pollVoteRepository, PostRepository postRepository,
                       MemberRepository memberRepository) {
        this.pollRepository = pollRepository;
        this.pollOptionRepository = pollOptionRepository;
        this.pollVoteRepository = pollVoteRepository;
        this.postRepository = postRepository;
        this.memberRepository = memberRepository;
    }

    /** 요청 값만 보고 알 수 있는 오류(400). 글 작성이 잠그기 전에 부른다. request가 null이면 투표 없는 글이다. */
    public void validate(PollCreateRequest request) {
        if (request == null) {
            return;
        }
        if (request.options().stream().map(String::strip).distinct().count() < request.options().size()) {
            throw new BusinessException(ErrorCode.DUPLICATE_POLL_OPTION);
        }
        Instant now = Instant.now();
        if (request.endsAt() != null && (request.endsAt().isBefore(now.plus(MIN_OPEN))
                || request.endsAt().isAfter(now.plus(MAX_OPEN)))) {
            throw new BusinessException(ErrorCode.INVALID_POLL_END);
        }
    }

    /** 새 글에 투표를 붙인다. {@link #validate}를 거친 값으로 부르고, request가 null이면 null을 돌려준다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public PollResponse create(Post post, PollCreateRequest request) {
        if (request == null) {
            return null;
        }
        // DB와 같은 정밀도로 맞춰, 작성 응답과 이후 조회의 값이 같게 한다
        Instant endsAt = request.endsAt() == null ? null : request.endsAt().truncatedTo(ChronoUnit.MICROS);
        Poll poll = pollRepository.save(new Poll(post, Boolean.TRUE.equals(request.multiple()), endsAt));
        List<PollOption> options = pollOptionRepository.saveAll(
                request.options().stream().map(text -> new PollOption(poll, text.strip())).toList());
        return PollResponse.from(poll, options, List.of());
    }

    /** 글 상세용. 투표가 없으면 null. viewerEmail은 로그인하지 않았으면 null. */
    public PollResponse findByPost(Long postId, String viewerEmail) {
        return pollRepository.findByPostId(postId)
                .map(poll -> PollResponse.from(poll, pollOptionRepository.findByPollIdOrderByIdAsc(poll.getId()),
                        viewerEmail == null ? List.of()
                                : pollVoteRepository.findOptionIdsByPollIdAndMemberEmail(poll.getId(), viewerEmail)))
                .orElse(null);
    }

    /** 고른 항목을 optionIds로 바꾼다. 같은 값이면 아무것도 바뀌지 않는다. 정지 중에도 되고(좋아요와 같음) 미인증이면 403이다. */
    @Transactional
    public PollResponse vote(String email, Long postId, PollVoteRequest request) {
        Member member = getMemberForUpdate(email);
        member.checkEmailVerified();
        Poll poll = getOpenPollForUpdate(member, postId);
        Set<Long> chosen = new HashSet<>(request.optionIds());
        if (!poll.isMultiple() && chosen.size() > 1) {
            throw new BusinessException(ErrorCode.SINGLE_CHOICE_POLL);
        }
        List<PollOption> options = pollOptionRepository.findByPollIdOrderByIdAsc(poll.getId());
        List<PollOption> chosenOptions = options.stream().filter(o -> chosen.contains(o.getId())).toList();
        if (chosenOptions.size() < chosen.size()) {
            throw new BusinessException(ErrorCode.INVALID_POLL_OPTION);
        }

        List<PollVote> votes = pollVoteRepository.findByPollIdAndMemberId(poll.getId(), member.getId());
        if (votes.isEmpty()) {
            poll.addVoter();
        }
        Set<Long> before = new HashSet<>();
        for (PollVote vote : votes) {
            before.add(vote.getPollOption().getId());
            if (!chosen.contains(vote.getPollOption().getId())) {
                remove(vote);
            }
        }
        for (PollOption option : chosenOptions) {
            if (!before.contains(option.getId())) {
                pollVoteRepository.save(new PollVote(option, member));
                option.addVote();
            }
        }
        return PollResponse.from(poll, options, chosenOptions.stream().map(PollOption::getId).toList());
    }

    /** 투표하지 않았어도 된다(멱등). 마감됐으면 409. */
    @Transactional
    public void cancel(String email, Long postId) {
        Member member = getMemberForUpdate(email);
        Poll poll = getOpenPollForUpdate(member, postId);
        List<PollVote> votes = pollVoteRepository.findByPollIdAndMemberId(poll.getId(), member.getId());
        if (!votes.isEmpty()) {
            votes.forEach(this::remove);
            poll.removeVoter();
        }
    }

    private void remove(PollVote vote) {
        pollVoteRepository.delete(vote);
        vote.getPollOption().removeVote();
    }

    /** 글을 잠그고 투표를 읽는다. 신고로 숨긴 남의 글은 좋아요처럼 404다(작성자·관리자는 됨, docs/33). */
    private Poll getOpenPollForUpdate(Member member, Long postId) {
        Post post = postRepository.findByIdForUpdate(postId)
                .filter(p -> !p.isHidden() || p.getMember().getId().equals(member.getId()) || member.isAdmin())
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
        Poll poll = pollRepository.findByPostId(post.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.POLL_NOT_FOUND));
        if (poll.isClosed(Instant.now())) {
            throw new BusinessException(ErrorCode.POLL_CLOSED);
        }
        return poll;
    }

    /** 잠금을 기다리는 동안 탈퇴했다면 이메일이 바뀌어 없는 회원(401)이 된다. */
    private Member getMemberForUpdate(String email) {
        return memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }
}
