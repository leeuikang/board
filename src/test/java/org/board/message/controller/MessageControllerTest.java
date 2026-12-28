package org.board.message.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.global.exception.RateLimitException;
import org.board.message.dto.MessageResponse;
import org.board.message.dto.MessageSendRequest;
import org.board.message.service.MessageService;
import org.board.notification.dto.UnreadCountResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 쪽지(docs/55)의 상태 코드. */
@WebMvcTest(MessageController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class MessageControllerTest {

    private static final MessageResponse MESSAGE =
            new MessageResponse(5L, "상대", 7L, "안녕하세요", LocalDateTime.now(), false);

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    MessageService messageService;

    private ResultActions send(String body) throws Exception {
        return mockMvc.perform(post("/api/messages").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 보내면_201이고_쪽지를_담는다() throws Exception {
        given(messageService.send("user@test.com", new MessageSendRequest(7L, "안녕하세요"))).willReturn(MESSAGE);

        send("{\"recipientId\": 7, \"content\": \"안녕하세요\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.partner").value("상대"))
                .andExpect(jsonPath("$.partnerId").value(7))
                .andExpect(jsonPath("$.content").value("안녕하세요"))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.read").value(false));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"recipientId\": 7}", "{\"recipientId\": 7, \"content\": \"\"}",
            "{\"recipientId\": 7, \"content\": \"  \\n \"}", "{\"content\": \"안녕\"}",
            "{\"recipientId\": \"abc\", \"content\": \"안녕\"}"})
    void 입력값이_틀리면_400이다(String body) throws Exception {
        send(body).andExpect(status().isBadRequest());
        verifyNoInteractions(messageService);
    }

    @Test
    void 내용은_1000자까지다() throws Exception {
        given(messageService.send(eq("user@test.com"), any())).willReturn(MESSAGE);

        send("{\"recipientId\": 7, \"content\": \"" + "가".repeat(1000) + "\"}").andExpect(status().isCreated());
        send("{\"recipientId\": 7, \"content\": \"" + "가".repeat(1001) + "\"}").andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {"CANNOT_MESSAGE_SELF", "MEMBER_SUSPENDED", "EMAIL_NOT_VERIFIED",
            "MEMBER_NOT_FOUND", "MEMBER_WITHDRAWN", "CANNOT_MESSAGE_BLOCKED"})
    void 보낼_수_없으면_오류_코드의_상태다(ErrorCode code) throws Exception {
        given(messageService.send(eq("user@test.com"), any())).willThrow(new BusinessException(code));

        send("{\"recipientId\": 7, \"content\": \"안녕\"}")
                .andExpect(status().is(code.getStatus().value()))
                .andExpect(jsonPath("$.message").value(code.getMessage()));
    }

    @Test
    void 한도를_넘으면_429와_Retry_After다() throws Exception {
        given(messageService.send(eq("user@test.com"), any()))
                .willThrow(new RateLimitException(ErrorCode.MESSAGE_RATE_LIMITED, 30));

        send("{\"recipientId\": 7, \"content\": \"안녕\"}")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "30"));
    }

    @Test
    void 목록과_안_읽은_수는_200이다() throws Exception {
        PageResponse<MessageResponse> page = new PageResponse<>(List.of(MESSAGE), 0, 10, 1, 1);
        given(messageService.findReceived("user@test.com", 0, 10)).willReturn(page);
        given(messageService.findSent("user@test.com", 0, 10)).willReturn(page);
        given(messageService.countUnread("user@test.com")).willReturn(new UnreadCountResponse(3));

        for (String box : List.of("received", "sent")) {
            mockMvc.perform(get("/api/members/me/messages/" + box))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].id").value(5))
                    .andExpect(jsonPath("$.totalElements").value(1));
        }
        mockMvc.perform(get("/api/members/me/messages/unread-count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(3));
    }

    @ParameterizedTest
    @ValueSource(strings = {"received", "sent"})
    void 페이지_값이_범위를_벗어나면_400이다(String box) throws Exception {
        String url = "/api/members/me/messages/" + box;
        mockMvc.perform(get(url).param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get(url).param("size", "0")).andExpect(status().isBadRequest());
        mockMvc.perform(get(url).param("size", "101")).andExpect(status().isBadRequest());
        verifyNoInteractions(messageService);
    }

    @Test
    void 읽음과_지우기는_204다() throws Exception {
        mockMvc.perform(post("/api/messages/5/read")).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/messages/5")).andExpect(status().isNoContent());

        verify(messageService).read("user@test.com", 5L);
        verify(messageService).delete("user@test.com", 5L);
    }

    @Test
    void 내_쪽지가_아니면_읽음과_지우기가_404다() throws Exception {
        willThrow(new BusinessException(ErrorCode.MESSAGE_NOT_FOUND)).given(messageService).read("user@test.com", 9L);
        willThrow(new BusinessException(ErrorCode.MESSAGE_NOT_FOUND)).given(messageService).delete("user@test.com", 9L);

        mockMvc.perform(post("/api/messages/9/read")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("쪽지를 찾을 수 없습니다."));
        mockMvc.perform(delete("/api/messages/9")).andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_401이다() throws Exception {
        send("{\"recipientId\": 7, \"content\": \"안녕\"}").andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/messages/received")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/messages/sent")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/me/messages/unread-count")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/messages/5/read")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/messages/5")).andExpect(status().isUnauthorized());
        verifyNoInteractions(messageService);
    }
}
