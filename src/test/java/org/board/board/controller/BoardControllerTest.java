package org.board.board.controller;

import org.board.board.dto.BoardCreateRequest;
import org.board.board.dto.BoardResponse;
import org.board.board.dto.BoardUpdateRequest;
import org.board.board.service.BoardService;
import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 게시판(docs/23)의 상태 코드. */
@WebMvcTest(BoardController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "admin@test.com")
class BoardControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    BoardService boardService;

    @Test
    @WithAnonymousUser
    void 게시판_목록은_로그인_없이_200이다() throws Exception {
        given(boardService.findAll()).willReturn(List.of(
                new BoardResponse("NOTICE", "공지", true), new BoardResponse("FREE", "자유", false)));

        mockMvc.perform(get("/api/boards"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("NOTICE"))
                .andExpect(jsonPath("$[0].name").value("공지"))
                .andExpect(jsonPath("$[0].adminOnly").value(true))
                .andExpect(jsonPath("$[1].code").value("FREE"));
    }

    @Test
    void 게시판_만들기는_201이고_adminOnly를_빼면_false다() throws Exception {
        given(boardService.create("admin@test.com", new BoardCreateRequest("EVENT", "이벤트", false)))
                .willReturn(new BoardResponse("EVENT", "이벤트", false));

        mockMvc.perform(post("/api/admin/boards").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code": "EVENT", "name": "이벤트"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("EVENT"));
    }

    @Test
    void 코드_형식이_틀리거나_이름이_없으면_400이다() throws Exception {
        for (String body : List.of(
                """
                {"code": "free", "name": "자유"}""",
                """
                {"code": "1ABC", "name": "숫자"}""",
                """
                {"code": "%s", "name": "긴 코드"}""".formatted("A".repeat(21)),
                """
                {"code": "EVENT", "name": " "}""",
                """
                {"code": "EVENT", "name": "%s"}""".formatted("가".repeat(31)))) {
            mockMvc.perform(post("/api/admin/boards").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(boardService);
    }

    @Test
    void 같은_코드는_409이고_관리자가_아니면_403이다() throws Exception {
        willThrow(new BusinessException(ErrorCode.DUPLICATE_BOARD)).given(boardService)
                .create("admin@test.com", new BoardCreateRequest("FREE", "자유", false));
        willThrow(new BusinessException(ErrorCode.FORBIDDEN)).given(boardService)
                .create("admin@test.com", new BoardCreateRequest("OTHER", "기타", false));

        mockMvc.perform(post("/api/admin/boards").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code": "FREE", "name": "자유"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이미 있는 게시판 코드입니다."));
        mockMvc.perform(post("/api/admin/boards").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code": "OTHER", "name": "기타"}
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    void 게시판_수정은_200이고_adminOnly가_없으면_400_없는_게시판은_404다() throws Exception {
        given(boardService.update("admin@test.com", "QNA", new BoardUpdateRequest("묻고 답하기", true)))
                .willReturn(new BoardResponse("QNA", "묻고 답하기", true));
        willThrow(new BusinessException(ErrorCode.BOARD_NOT_FOUND)).given(boardService)
                .update("admin@test.com", "NONE", new BoardUpdateRequest("이름", false));

        mockMvc.perform(put("/api/admin/boards/QNA").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "묻고 답하기", "adminOnly": true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.adminOnly").value(true));
        mockMvc.perform(put("/api/admin/boards/QNA").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "묻고 답하기"}
                                """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/admin/boards/NONE").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "이름", "adminOnly": false}
                                """))
                .andExpect(status().isNotFound());
    }

    @Test
    void 게시판_삭제는_204이고_글이_있으면_409_없는_게시판은_404다() throws Exception {
        willThrow(new BusinessException(ErrorCode.BOARD_NOT_EMPTY)).given(boardService).delete("admin@test.com", "FREE");
        willThrow(new BusinessException(ErrorCode.BOARD_NOT_FOUND)).given(boardService).delete("admin@test.com", "NONE");

        mockMvc.perform(delete("/api/admin/boards/EMPTY")).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/admin/boards/FREE"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("글이 있는 게시판은 삭제할 수 없습니다."));
        mockMvc.perform(delete("/api/admin/boards/NONE")).andExpect(status().isNotFound());
        verify(boardService).delete("admin@test.com", "EMPTY");
    }

    @Test
    @WithAnonymousUser
    void 관리_API는_로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(post("/api/admin/boards").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"X\", \"name\": \"x\"}")).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/admin/boards/X").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"x\", \"adminOnly\": false}")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/admin/boards/X")).andExpect(status().isUnauthorized());
        verifyNoInteractions(boardService);
    }
}
