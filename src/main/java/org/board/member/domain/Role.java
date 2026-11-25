package org.board.member.domain;

public enum Role {
    USER,
    /** 남의 글·댓글을 지우고 신고를 처리한다. 남의 글·댓글을 고칠 수는 없다(docs/13). */
    ADMIN
}
