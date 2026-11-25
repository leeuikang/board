package org.board.comment.service;

import org.board.comment.domain.Comment;
import org.board.comment.dto.CommentCreateRequest;
import org.board.comment.dto.CommentResponse;
import org.board.comment.dto.CommentUpdateRequest;
import org.board.comment.dto.MyCommentResponse;
import org.board.comment.repository.CommentRepository;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CommentService {

    private final CommentRepository commentRepository;
    private final PostRepository postRepository;
    private final MemberRepository memberRepository;
    private final SecurityEventLogger securityEventLogger;

    public CommentService(CommentRepository commentRepository, PostRepository postRepository,
                          MemberRepository memberRepository, SecurityEventLogger securityEventLogger) {
        this.commentRepository = commentRepository;
        this.postRepository = postRepository;
        this.memberRepository = memberRepository;
        this.securityEventLogger = securityEventLogger;
    }

    @Transactional
    public CommentResponse create(String email, Long postId, CommentCreateRequest request) {
        // 탈퇴처럼 회원을 먼저, 글은 그다음에 잠근다(docs/10). 탈퇴가 끝나길 기다렸다면 회원을 찾지 못해 401이다.
        Member member = memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        // 글을 잠가 동시에 진행되는 글 삭제와 겹치지 않게 한다
        Post post = postRepository.findByIdForUpdate(postId)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
        Comment comment = commentRepository.save(new Comment(post, request.content(), member));
        return CommentResponse.from(comment);
    }

    /** 오래된 순. */
    public PageResponse<CommentResponse> findAllByPost(Long postId, int page, int size) {
        if (!postRepository.existsById(postId)) {
            throw new BusinessException(ErrorCode.POST_NOT_FOUND);
        }
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "id"));
        return PageResponse.from(commentRepository.findByPostId(postId, pageable).map(CommentResponse::from));
    }

    public PageResponse<MyCommentResponse> findMine(String email, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return PageResponse.from(
                commentRepository.findByMemberEmail(email, pageable).map(MyCommentResponse::from));
    }

    @Transactional
    public CommentResponse update(String email, Long id, CommentUpdateRequest request) {
        Comment comment = getOwnedComment(email, id);
        comment.update(request.content());
        commentRepository.flush(); // 응답에 갱신된 updatedAt을 담기 위해 auditing을 먼저 반영
        return CommentResponse.from(comment);
    }

    /** 작성자나 관리자가 지운다(docs/13). 관리자가 남의 댓글을 지우면 보안 로그에 남긴다. */
    @Transactional
    public void delete(String email, Long id) {
        Comment comment = getCommentWithPostLocked(id);
        if (!comment.isWrittenBy(email)) {
            Member admin = memberRepository.findByEmail(email)
                    .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
            if (!admin.isAdmin()) {
                throw new BusinessException(ErrorCode.FORBIDDEN);
            }
            securityEventLogger.adminDeletedComment(admin.getId(), id);
        }
        commentRepository.delete(comment);
    }

    /** 수정용. 관리자도 남의 댓글은 고칠 수 없다(docs/13). */
    private Comment getOwnedComment(String email, Long id) {
        Comment comment = getCommentWithPostLocked(id);
        if (!comment.isWrittenBy(email)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return comment;
    }

    /**
     * 수정·삭제용. 댓글이 달린 글을 잠가 글 삭제(댓글 연쇄 삭제)와 겹치지 않게 한다.
     * 잠금을 기다리는 동안 글이 삭제됐다면 댓글도 함께 삭제된 것이다.
     */
    private Comment getCommentWithPostLocked(Long id) {
        Comment comment = getComment(id);
        if (postRepository.findByIdForUpdate(comment.getPost().getId()).isEmpty()) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        return comment;
    }

    private Comment getComment(Long id) {
        return commentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
    }
}
