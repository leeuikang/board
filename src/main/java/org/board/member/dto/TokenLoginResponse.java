package org.board.member.dto;

public record TokenLoginResponse(String accessToken, String tokenType, MemberResponse member) {
}
