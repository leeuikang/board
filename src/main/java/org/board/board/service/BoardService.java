package org.board.board.service;

import org.board.audit.domain.AdminAuditAction;
import org.board.audit.service.AdminAuditLogService;
import org.board.board.domain.Board;
import org.board.board.dto.BoardCreateRequest;
import org.board.board.dto.BoardResponse;
import org.board.board.dto.BoardUpdateRequest;
import org.board.board.repository.BoardRepository;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.post.repository.PostRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 게시판 목록과 관리자의 게시판 관리(docs/23). 관리자인지는 DB의 현재 역할로 본다(docs/13). */
@Service
@Transactional(readOnly = true)
public class BoardService {

    private final BoardRepository boardRepository;
    private final PostRepository postRepository;
    private final MemberRepository memberRepository;
    private final AdminAuditLogService adminAuditLogService;

    public BoardService(BoardRepository boardRepository, PostRepository postRepository,
                        MemberRepository memberRepository, AdminAuditLogService adminAuditLogService) {
        this.boardRepository = boardRepository;
        this.postRepository = postRepository;
        this.memberRepository = memberRepository;
        this.adminAuditLogService = adminAuditLogService;
    }

    /** 만든 순서. */
    public List<BoardResponse> findAll() {
        return boardRepository.findAllByOrderByIdAsc().stream().map(BoardResponse::from).toList();
    }

    @Transactional
    public BoardResponse create(String adminEmail, BoardCreateRequest request) {
        Member admin = getAdmin(adminEmail);
        if (boardRepository.findByCode(request.code()).isPresent()) {
            throw new BusinessException(ErrorCode.DUPLICATE_BOARD);
        }
        Board board;
        try {
            board = boardRepository.saveAndFlush(new Board(request.code(), request.name().strip(), request.adminOnly()));
        } catch (DataIntegrityViolationException e) { // 동시에 같은 코드로 만들어 unique 제약에 걸린 경우
            throw new BusinessException(ErrorCode.DUPLICATE_BOARD);
        }
        adminAuditLogService.record(admin, AdminAuditAction.BOARD_CREATED, board.getCode(), board.getName());
        return BoardResponse.from(board);
    }

    /** 게시판 행을 잠가, 진행 중인 글 작성·이동이 끝난 뒤 바꾼다. 이름·관리자 전용이 실제로 바뀌었을 때만 작업 기록에 남긴다(docs/40). */
    @Transactional
    public BoardResponse update(String adminEmail, String code, BoardUpdateRequest request) {
        Member admin = getAdmin(adminEmail);
        Board board = getBoardForUpdate(code);
        String name = request.name().strip();
        if (!board.getName().equals(name) || board.isAdminOnly() != request.adminOnly()) {
            board.update(name, request.adminOnly());
            adminAuditLogService.record(admin, AdminAuditAction.BOARD_UPDATED, code,
                    name + ", adminOnly=" + request.adminOnly()); // 무엇이 바뀌었는지 알 수 있게 둘 다 남긴다
        }
        boardRepository.flush(); // 응답에 갱신된 updatedAt을 담기 위해
        return BoardResponse.from(board);
    }

    /**
     * 글이 없는 게시판만 지운다(글이 있으면 409). 게시판 행을 잠가 글 작성·이동(공유 잠금)과 줄 세우므로,
     * 겹친 작성이 먼저 끝났으면 여기서 그 글을 보고 409가 되고, 삭제가 먼저 끝났으면 작성이 400(없는 게시판)이 된다.
     */
    @Transactional
    public void delete(String adminEmail, String code) {
        Member admin = getAdmin(adminEmail);
        Board board = getBoardForUpdate(code);
        if (postRepository.existsByBoardId(board.getId())) {
            throw new BusinessException(ErrorCode.BOARD_NOT_EMPTY);
        }
        boardRepository.delete(board);
        adminAuditLogService.record(admin, AdminAuditAction.BOARD_DELETED, code, board.getName());
    }

    private Member getAdmin(String email) {
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (!member.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return member;
    }

    private Board getBoardForUpdate(String code) {
        return boardRepository.findByCodeForUpdate(code)
                .orElseThrow(() -> new BusinessException(ErrorCode.BOARD_NOT_FOUND));
    }
}
