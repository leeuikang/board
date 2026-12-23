package org.board.attachment.controller;

import org.board.attachment.dto.AttachmentFile;
import org.board.attachment.dto.AttachmentResponse;
import org.board.attachment.service.AttachmentService;
import org.board.global.config.PermitAllLoginStateChecker;
import org.board.global.config.SecurityConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AttachmentController.class)
@Import({SecurityConfig.class, PermitAllLoginStateChecker.class})
@WithMockUser(username = "user@test.com")
class AttachmentControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    AttachmentService attachmentService;

    @Test
    void 올리면_201과_파일_정보를_반환한다() throws Exception {
        given(attachmentService.upload(eq("user@test.com"), any()))
                .willReturn(new AttachmentResponse(5L, "cat.png", "image/png", 3, "/api/attachments/5"));

        mockMvc.perform(multipart("/api/attachments").file(new MockMultipartFile("file", "cat.png", "image/png", new byte[3])))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.originalName").value("cat.png"))
                .andExpect(jsonPath("$.contentType").value("image/png"))
                .andExpect(jsonPath("$.size").value(3))
                .andExpect(jsonPath("$.url").value("/api/attachments/5"));
    }

    @Test
    void file_파트가_없으면_서비스가_빈_파일로_400을_낸다() throws Exception {
        given(attachmentService.upload(eq("user@test.com"), isNull()))
                .willThrow(new BusinessException(ErrorCode.EMPTY_ATTACHMENT));

        mockMvc.perform(multipart("/api/attachments"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: 빈 파일은 올릴 수 없습니다."));
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_올릴_수_없다() throws Exception {
        mockMvc.perform(multipart("/api/attachments").file(new MockMultipartFile("file", new byte[3])))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithAnonymousUser
    void 받기는_확인한_형식과_nosniff_원래_이름_캐시_헤더를_붙인다() throws Exception {
        byte[] bytes = {1, 2, 3};
        given(attachmentService.download(5L, null))
                .willReturn(new AttachmentFile("고양이 \"사진\".png", "image/png", 3, new ByteArrayResource(bytes)));

        mockMvc.perform(get("/api/attachments/5"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("Content-Length", "3"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; sandbox"))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("filename*=UTF-8''%EA%B3%A0%EC%96%91%EC%9D%B4%20%22%EC%82%AC%EC%A7%84%22.png")))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("inline")))
                .andExpect(header().string("Cache-Control", "max-age=3600, private"))
                .andExpect(content().bytes(bytes));
    }

    @Test
    void 볼_수_없는_파일은_404() throws Exception {
        given(attachmentService.download(5L, "user@test.com"))
                .willThrow(new BusinessException(ErrorCode.ATTACHMENT_NOT_FOUND));

        mockMvc.perform(get("/api/attachments/5"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("파일을 찾을 수 없습니다."));
    }

    @Test
    void 지우면_204를_반환한다() throws Exception {
        mockMvc.perform(delete("/api/attachments/5")).andExpect(status().isNoContent());

        verify(attachmentService).delete("user@test.com", 5L);
    }

    @Test
    void 없는_파일을_지우면_404_글에_붙은_파일이면_409() throws Exception {
        willThrow(new BusinessException(ErrorCode.ATTACHMENT_NOT_FOUND)).given(attachmentService).delete("user@test.com", 5L);
        willThrow(new BusinessException(ErrorCode.ATTACHMENT_IN_USE)).given(attachmentService).delete("user@test.com", 6L);

        mockMvc.perform(delete("/api/attachments/5")).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/attachments/6"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @WithAnonymousUser
    void 로그인하지_않으면_지울_수_없다() throws Exception {
        mockMvc.perform(delete("/api/attachments/5")).andExpect(status().isUnauthorized());
    }
}
