package org.board.global.exception;

/** 게시하려는 임시 글이 글 작성의 입력값 검증을 통과하지 못했다(docs/35). 400이고 메시지는 요청 값 검증과 같은 "필드: 메시지"다. */
public class InvalidDraftException extends BusinessException {

    public InvalidDraftException(String field, String message) {
        super(ErrorCode.INVALID_DRAFT, field + ": " + message);
    }
}
