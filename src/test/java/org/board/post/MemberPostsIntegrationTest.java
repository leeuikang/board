package org.board.post;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 회원 글 목록(docs/27)은 숫자 id 경로만 공개다. 내 글 목록(/api/members/me/posts)은 여전히 로그인이 필요하다. */
@SpringBootTest
@AutoConfigureMockMvc
class MemberPostsIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void 회원_글_목록은_로그인_없이_되고_내_글_목록은_401이다() throws Exception {
        String body = mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "public-posts@test.com", "password": "password1", "nickname": "공개회원"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = body.replaceAll(".*\"id\":(\\d+).*", "$1");

        mockMvc.perform(get("/api/members/" + id + "/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("공개회원"))
                .andExpect(jsonPath("$.posts.totalElements").value(0));
        mockMvc.perform(get("/api/members/999999999/posts"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/members/me/posts")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/abc/posts")).andExpect(status().isUnauthorized());
    }
}
