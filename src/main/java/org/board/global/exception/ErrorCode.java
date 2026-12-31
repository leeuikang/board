package org.board.global.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

    POST_NOT_FOUND(HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다."),
    DRAFT_NOT_FOUND(HttpStatus.NOT_FOUND, "임시 글을 찾을 수 없습니다."),
    COMMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "댓글을 찾을 수 없습니다."),
    BOARD_NOT_FOUND(HttpStatus.NOT_FOUND, "게시판을 찾을 수 없습니다."),
    POLL_NOT_FOUND(HttpStatus.NOT_FOUND, "투표를 찾을 수 없습니다."),
    ATTACHMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "파일을 찾을 수 없습니다."),
    INVALID_BOARD(HttpStatus.BAD_REQUEST, "board: 없는 게시판입니다."),
    DUPLICATE_POLL_OPTION(HttpStatus.BAD_REQUEST, "poll.options: 같은 항목이 있습니다."),
    INVALID_POLL_END(HttpStatus.BAD_REQUEST, "poll.endsAt: 마감은 10분 뒤부터 1년 뒤까지여야 합니다."),
    INVALID_POLL_OPTION(HttpStatus.BAD_REQUEST, "optionIds: 이 투표에 없는 항목입니다."),
    SINGLE_CHOICE_POLL(HttpStatus.BAD_REQUEST, "optionIds: 하나만 고를 수 있는 투표입니다."),
    EMPTY_ATTACHMENT(HttpStatus.BAD_REQUEST, "file: 빈 파일은 올릴 수 없습니다."),
    UNSUPPORTED_ATTACHMENT_TYPE(HttpStatus.BAD_REQUEST, "file: JPEG, PNG, GIF, WebP 이미지만 올릴 수 있습니다."),
    INVALID_ATTACHMENTS(HttpStatus.BAD_REQUEST, "attachmentIds: 붙일 수 없는 파일입니다. (직접 올리지 않았거나 다른 글에 붙은 파일)"),
    ATTACHMENT_LIMIT_EXCEEDED(HttpStatus.BAD_REQUEST, "attachmentIds: 글 하나에 붙일 수 있는 파일 수를 넘었습니다."),
    ATTACHMENT_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "file: 파일이 너무 큽니다."),
    INVALID_PASSWORD_RESET_TOKEN(HttpStatus.BAD_REQUEST, "token: 잘못되었거나 만료된 링크입니다. 비밀번호 재설정을 다시 요청해 주세요."),
    INVALID_EMAIL_VERIFICATION_TOKEN(HttpStatus.BAD_REQUEST, "token: 잘못되었거나 만료된 링크입니다. 인증 메일을 다시 요청해 주세요."),
    INVALID_EMAIL_CHANGE_TOKEN(HttpStatus.BAD_REQUEST, "token: 잘못되었거나 만료된 링크입니다. 이메일 변경을 다시 요청해 주세요."),
    INVALID_SOCIAL_SIGN_UP(HttpStatus.BAD_REQUEST, "소셜 가입 시간이 지났습니다. 소셜 로그인을 다시 해 주세요."),
    SAME_EMAIL(HttpStatus.BAD_REQUEST, "newEmail: 지금 이메일과 같습니다."),
    INVALID_PARENT_COMMENT(HttpStatus.BAD_REQUEST, "parentId: 답글을 달 수 없는 댓글입니다. (다른 글의 댓글이거나 삭제된 댓글)"),
    NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "알림을 찾을 수 없습니다."),
    MESSAGE_NOT_FOUND(HttpStatus.NOT_FOUND, "쪽지를 찾을 수 없습니다."),
    ALREADY_DELETED(HttpStatus.NOT_FOUND, "요청한 대상이 이미 삭제되었습니다."),
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다."),
    MEMBER_WITHDRAWN(HttpStatus.NOT_FOUND, "탈퇴한 회원입니다."),
    SOCIAL_PROVIDER_NOT_FOUND(HttpStatus.NOT_FOUND, "지원하지 않는 소셜 로그인입니다."),
    SOCIAL_ACCOUNT_NOT_LINKED(HttpStatus.NOT_FOUND, "연결된 소셜 계정이 없습니다."),
    PROFILE_IMAGE_NOT_FOUND(HttpStatus.NOT_FOUND, "프로필 이미지가 없습니다."),
    EMPTY_MEMBER_UPDATE(HttpStatus.BAD_REQUEST, "nickname: 닉네임이나 자기소개 중 하나는 있어야 합니다."),
    REPORT_DETAIL_REQUIRED(HttpStatus.BAD_REQUEST, "detail: 기타 사유는 설명이 필요합니다."),
    SUSPEND_REASON_REQUIRED(HttpStatus.BAD_REQUEST, "reason: 정지하려면 사유가 필요합니다."),
    SUSPEND_DAYS_REQUIRED(HttpStatus.BAD_REQUEST, "suspendDays: 사유를 보내려면 정지 기간이 필요합니다."),
    INVALID_SORT(HttpStatus.BAD_REQUEST, "sort: latest, likes, views, comments 중 하나여야 합니다."),
    INVALID_COMMENT_SORT(HttpStatus.BAD_REQUEST, "sort: oldest, likes 중 하나여야 합니다."),
    INVALID_PERIOD(HttpStatus.BAD_REQUEST, "period: day, week, month 중 하나여야 합니다."),
    INVALID_NOTIFICATION_SETTING(HttpStatus.BAD_REQUEST, "알림 종류는 COMMENT, REPLY, MENTION, REPORT_PROCESSED, SUBSCRIBED_COMMENT 중 하나이고 값은 true 또는 false여야 합니다."),
    EMPTY_DRAFT(HttpStatus.BAD_REQUEST, "title: 제목이나 본문 중 하나는 있어야 합니다."),
    INVALID_DRAFT(HttpStatus.BAD_REQUEST, "게시할 수 없는 임시 글입니다."),
    CANNOT_BLOCK_SELF(HttpStatus.BAD_REQUEST, "자기 자신은 차단할 수 없습니다."),
    CANNOT_FOLLOW_SELF(HttpStatus.BAD_REQUEST, "자기 자신은 팔로우할 수 없습니다."),
    CANNOT_SUBSCRIBE_OWN_POST(HttpStatus.BAD_REQUEST, "자신의 글은 구독할 수 없습니다. 댓글이 달리면 이미 알림을 받습니다."),
    CANNOT_MESSAGE_SELF(HttpStatus.BAD_REQUEST, "recipientId: 자기 자신에게는 쪽지를 보낼 수 없습니다."),
    CANNOT_REPORT_OWN_POST(HttpStatus.BAD_REQUEST, "자신의 글은 신고할 수 없습니다."),
    CANNOT_REPORT_OWN_COMMENT(HttpStatus.BAD_REQUEST, "자신의 댓글은 신고할 수 없습니다."),
    PASSWORD_TOO_LONG(HttpStatus.BAD_REQUEST, "password: 비밀번호가 너무 깁니다. (최대 72바이트)"),
    NEW_PASSWORD_TOO_LONG(HttpStatus.BAD_REQUEST, "newPassword: 비밀번호가 너무 깁니다. (최대 72바이트)"),
    WRONG_PASSWORD(HttpStatus.BAD_REQUEST, "현재 비밀번호가 올바르지 않습니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
    ADMIN_ONLY_BOARD(HttpStatus.FORBIDDEN, "관리자만 글을 쓸 수 있는 게시판입니다."),
    CANNOT_DEMOTE_ADMIN(HttpStatus.FORBIDDEN, "관리자는 강등할 수 없습니다."),
    CANNOT_SUSPEND_ADMIN(HttpStatus.FORBIDDEN, "관리자는 정지할 수 없습니다."),
    CANNOT_PROMOTE_SUSPENDED(HttpStatus.FORBIDDEN, "정지된 회원은 관리자로 바꿀 수 없습니다. 먼저 정지를 해제해 주세요."),
    MEMBER_SUSPENDED(HttpStatus.FORBIDDEN, "정지된 회원입니다."),
    EMAIL_NOT_VERIFIED(HttpStatus.FORBIDDEN, "이메일 인증이 필요합니다."),
    SIGN_UP_SUSPENDED(HttpStatus.FORBIDDEN, "정지 중에 탈퇴한 이메일은 정지가 끝날 때까지 다시 가입할 수 없습니다."),
    EMAIL_CHANGE_SUSPENDED(HttpStatus.FORBIDDEN, "정지 중에 탈퇴한 이메일은 정지가 끝날 때까지 쓸 수 없습니다."),
    ADMIN_CANNOT_WITHDRAW(HttpStatus.FORBIDDEN, "관리자는 탈퇴할 수 없습니다. 먼저 관리자 권한을 해제해 주세요."),
    PASSWORD_ATTEMPTS_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "비밀번호를 너무 많이 틀렸습니다. 잠시 후 다시 시도해 주세요."),
    POST_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "글을 너무 자주 작성했습니다. 잠시 후 다시 시도해 주세요."),
    COMMENT_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "댓글을 너무 자주 작성했습니다. 잠시 후 다시 시도해 주세요."),
    POST_EDIT_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "글을 너무 자주 수정했습니다. 잠시 후 다시 시도해 주세요."),
    ATTACHMENT_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "파일을 너무 자주 올렸습니다. 잠시 후 다시 시도해 주세요."),
    MESSAGE_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "쪽지를 너무 자주 보냈습니다. 잠시 후 다시 시도해 주세요."),
    PASSWORD_RESET_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "비밀번호 재설정 메일을 너무 자주 요청했습니다. 잠시 후 다시 시도해 주세요."),
    EMAIL_VERIFICATION_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "인증 메일을 너무 자주 요청했습니다. 잠시 후 다시 시도해 주세요."),
    EMAIL_CHANGE_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "이메일 변경을 너무 자주 요청했습니다. 잠시 후 다시 시도해 주세요."),
    DUPLICATE_EMAIL(HttpStatus.CONFLICT, "이미 가입된 이메일입니다."),
    SOCIAL_ACCOUNT_ALREADY_LINKED(HttpStatus.CONFLICT, "이미 연결한 소셜 로그인입니다. 먼저 연결을 해제해 주세요."),
    PASSWORD_NOT_SET(HttpStatus.CONFLICT, "비밀번호를 정하지 않아 연결을 해제할 수 없습니다. 먼저 비밀번호 재설정으로 비밀번호를 정해 주세요."),
    DUPLICATE_BOARD(HttpStatus.CONFLICT, "이미 있는 게시판 코드입니다."),
    BLOCK_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "차단은 최대 1,000명까지 할 수 있습니다. 차단을 해제한 뒤 다시 시도해 주세요."),
    CANNOT_FOLLOW_BLOCKED(HttpStatus.CONFLICT, "차단한 회원은 팔로우할 수 없습니다. 먼저 차단을 해제해 주세요."),
    FOLLOW_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "팔로우는 최대 1,000명까지 할 수 있습니다. 팔로우를 취소한 뒤 다시 시도해 주세요."),
    SUBSCRIPTION_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "구독은 최대 1,000개까지 할 수 있습니다. 구독을 취소한 뒤 다시 시도해 주세요."),
    CANNOT_MESSAGE_BLOCKED(HttpStatus.CONFLICT, "차단한 회원에게는 쪽지를 보낼 수 없습니다. 먼저 차단을 해제해 주세요."),
    DRAFT_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "임시 저장은 20개까지 할 수 있습니다."),
    UNATTACHED_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "글에 붙지 않은 파일이 너무 많습니다. 올린 파일을 글에 붙이거나 지운 뒤 다시 올려 주세요."),
    ATTACHMENT_IN_USE(HttpStatus.CONFLICT, "글에 붙은 파일은 지울 수 없습니다. 글에서 먼저 빼 주세요."),
    POLL_CLOSED(HttpStatus.CONFLICT, "마감된 투표입니다."),
    BOARD_NOT_EMPTY(HttpStatus.CONFLICT, "글이 있는 게시판은 삭제할 수 없습니다."),
    ALREADY_REPORTED(HttpStatus.CONFLICT, "이미 신고한 글입니다."),
    ALREADY_REPORTED_COMMENT(HttpStatus.CONFLICT, "이미 신고한 댓글입니다."),
    ALREADY_REPORTED_MESSAGE(HttpStatus.CONFLICT, "이미 신고한 쪽지입니다."),
    REPORTED_POST_LOCKED(HttpStatus.CONFLICT, "신고가 처리될 때까지 글을 수정하거나 삭제할 수 없습니다."),
    REPORTED_COMMENT_LOCKED(HttpStatus.CONFLICT, "신고가 처리될 때까지 댓글을 수정하거나 삭제할 수 없습니다."),
    NO_PENDING_REPORTS(HttpStatus.CONFLICT, "처리되지 않은 신고가 없습니다.");

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }
}
