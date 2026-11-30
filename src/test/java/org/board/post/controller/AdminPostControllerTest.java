package org.board.post.controller;

import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.post.service.PostService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 고정 공지 지정·해제(docs/24)의 상태 코드. */
@WebMvcTest(AdminPostController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "admin@test.com")
class AdminPostControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    PostService postService;

    @Test
    void 고정과_해제는_204다() throws Exception {
        mockMvc.perform(put("/api/admin/posts/1/pin")).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/admin/posts/1/pin")).andExpect(status().isNoContent());

        verify(postService).pin("admin@test.com", 1L);
        verify(postService).unpin("admin@test.com", 1L);
    }

    @Test
    void 관리자가_아니면_403_없는_글은_404다() throws Exception {
        willThrow(new BusinessException(ErrorCode.FORBIDDEN)).given(postService).pin("admin@test.com", 1L);
        willThrow(new BusinessException(ErrorCode.POST_NOT_FOUND)).given(postService).unpin("admin@test.com", 9L);

        mockMvc.perform(put("/api/admin/posts/1/pin")).andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/admin/posts/9/pin")).andExpect(status().isNotFound());
    }

    @Test
    void id가_숫자가_아니면_400이다() throws Exception {
        mockMvc.perform(put("/api/admin/posts/abc/pin")).andExpect(status().isBadRequest());
        verifyNoInteractions(postService);
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(put("/api/admin/posts/1/pin")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/admin/posts/1/pin")).andExpect(status().isUnauthorized());
        verifyNoInteractions(postService);
    }
}
