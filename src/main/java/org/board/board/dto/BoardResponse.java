package org.board.board.dto;

import org.board.board.domain.Board;

/** 게시판(docs/23). 글 응답의 board에도 쓴다. */
public record BoardResponse(
        String code,
        String name,
        boolean adminOnly
) {

    public static BoardResponse from(Board board) {
        return new BoardResponse(board.getCode(), board.getName(), board.isAdminOnly());
    }
}
