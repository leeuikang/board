package org.board.board.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.board.board.dto.BoardCreateRequest;
import org.board.board.dto.BoardResponse;
import org.board.board.dto.BoardUpdateRequest;
import org.board.board.service.BoardService;
import org.board.global.config.ApiErrors;
import org.board.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;

/** 게시판 목록(공개)과 관리자의 게시판 관리(docs/23). */
@Tag(name = "게시판")
@RestController
public class BoardController {

    private final BoardService boardService;

    public BoardController(BoardService boardService) {
        this.boardService = boardService;
    }

    @Operation(summary = "게시판 목록 (만든 순서)")
    @SecurityRequirements // 로그인 없이 호출할 수 있다
    @GetMapping("/api/boards")
    public List<BoardResponse> findAll() {
        return boardService.findAll();
    }

    @Operation(summary = "게시판 만들기 (관리자)", description = "adminOnly면 관리자만 글을 쓰고, board 없이 조회한 전체 목록에서 빠진다.")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.DUPLICATE_BOARD})
    @PostMapping("/api/admin/boards")
    @ResponseStatus(HttpStatus.CREATED)
    public BoardResponse create(Principal principal, @Valid @RequestBody BoardCreateRequest request) {
        return boardService.create(principal.getName(), request);
    }

    @Operation(summary = "게시판 수정 (관리자, 코드는 바꿀 수 없음)")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.BOARD_NOT_FOUND})
    @PutMapping("/api/admin/boards/{code}")
    public BoardResponse update(Principal principal, @PathVariable String code,
                                @Valid @RequestBody BoardUpdateRequest request) {
        return boardService.update(principal.getName(), code, request);
    }

    @Operation(summary = "게시판 삭제 (관리자, 글이 없는 게시판만)")
    @ApiErrors({ErrorCode.FORBIDDEN, ErrorCode.BOARD_NOT_FOUND, ErrorCode.BOARD_NOT_EMPTY})
    @DeleteMapping("/api/admin/boards/{code}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal principal, @PathVariable String code) {
        boardService.delete(principal.getName(), code);
    }
}
