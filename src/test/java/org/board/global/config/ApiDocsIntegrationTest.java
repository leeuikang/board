package org.board.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API 문서(docs/19): 로그인 없이 볼 수 있고, 모든 API와 인증 방식이 담기며, 다른 API의 권한은 그대로다. */
@SpringBootTest
@AutoConfigureMockMvc
class ApiDocsIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    /** 컨트롤러의 모든 경로(+ Security 필터가 처리하는 로그아웃). JWT 모드 전용인 /api/auth/refresh는 세션 모드라 없다. */
    private static final String[] PATHS = {
            "/api/members", "/api/members/me", "/api/members/me/password",
            "/api/members/me/posts", "/api/members/me/comments", "/api/members/me/bookmarks", "/api/members/me/subscriptions",
            "/api/auth/login", "/api/auth/logout",
            "/api/posts", "/api/posts/{id}", "/api/posts/{id}/likes", "/api/posts/{id}/bookmarks", "/api/posts/{id}/subscription", "/api/posts/{id}/revisions",
            "/api/posts/{postId}/comments", "/api/posts/{postId}/reports",
            "/api/comments/{id}", "/api/comments/{id}/replies", "/api/comments/{commentId}/reports",
            "/api/admin/members/role", "/api/admin/reports", "/api/admin/reports/comments",
            "/api/admin/reports/posts/{postId}/dismiss", "/api/admin/reports/comments/{commentId}/dismiss",
    };

    @Test
    void 로그인_없이_OpenAPI_문서를_볼_수_있고_모든_API가_담긴다() throws Exception {
        var result = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Board API"));
        for (String path : PATHS) {
            result.andExpect(jsonPath("$.paths", hasKey(path)));
        }
        // 테스트용 엔드포인트나 내부 경로가 섞이지 않는다
        result.andExpect(jsonPath("$.paths", not(hasKey("/actuator/health"))));
    }

    @Test
    void 문서에_세션과_JWT_인증_방식이_있고_공개_API만_자물쇠가_없다() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.components.securitySchemes.session.in").value("cookie"))
                .andExpect(jsonPath("$.components.securitySchemes.session.name").value("JSESSIONID"))
                .andExpect(jsonPath("$.components.securitySchemes.jwt.scheme").value("bearer"))
                // 기본은 로그인 필요(세션 또는 JWT)
                .andExpect(jsonPath("$.security[0].session").exists())
                .andExpect(jsonPath("$.security[1].jwt").exists())
                // 공개 API는 빈 security로 덮어쓴다
                .andExpect(jsonPath("$.paths['/api/posts'].get.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/auth/login'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/members'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/comments/{id}/replies'].get.security").isEmpty())
                // 로그인이 필요한 API는 덮어쓰지 않는다(전역 설정을 따른다)
                .andExpect(jsonPath("$.paths['/api/posts'].post.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/posts'].get.summary").value(containsString("게시글 목록")));
    }

    @Test
    void 로그인_없이_Swagger_UI를_볼_수_있다() throws Exception {
        mockMvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    void 문서_경로를_열어도_다른_API의_권한은_그대로다() throws Exception {
        mockMvc.perform(get("/api/members/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/posts")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/reports")).andExpect(status().isUnauthorized());
        // 로그아웃은 문서에 공개로 적었다: 로그인하지 않아도 204다
        mockMvc.perform(post("/api/auth/logout")).andExpect(status().isNoContent());
        // 문서 경로라도 GET만 공개한다
        mockMvc.perform(post("/v3/api-docs")).andExpect(status().isUnauthorized());
    }

    @Test
    void 모든_API에_요약과_묶음이_있고_공개_API는_정확히_SecurityConfig의_공개_목록과_같다() throws Exception {
        String json = mockMvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        com.jayway.jsonpath.DocumentContext doc = com.jayway.jsonpath.JsonPath.parse(json);
        java.util.Map<String, java.util.Map<String, java.util.Map<String, Object>>> paths = doc.read("$.paths");
        java.util.Set<String> publicOps = new java.util.TreeSet<>();
        paths.forEach((path, ops) -> ops.forEach((method, op) -> {
            String name = method.toUpperCase() + " " + path;
            org.assertj.core.api.Assertions.assertThat(op.get("summary")).as(name + " summary").isNotNull();
            org.assertj.core.api.Assertions.assertThat((java.util.List<?>) op.get("tags")).as(name + " tags").isNotEmpty();
            if (op.containsKey("security") && ((java.util.List<?>) op.get("security")).isEmpty()) {
                publicOps.add(name);
            }
        }));
        // 세션 모드라 토큰 재발급(POST /api/auth/refresh)은 없다. JWT 모드는 JwtApiDocsIntegrationTest에서 본다.
        org.assertj.core.api.Assertions.assertThat(publicOps).containsExactlyInAnyOrder(
                "POST /api/members", "POST /api/auth/login", "POST /api/auth/logout",
                "GET /api/members/{id}", "GET /api/members/{id}/profile-image", // docs/53
                "GET /api/auth/oauth2/{provider}", "POST /api/auth/oauth2/sign-up", // docs/56
                "GET /api/posts", "GET /api/posts/{id}", "GET /api/posts/{postId}/comments",
                "GET /api/comments/{id}/replies", "GET /api/boards", "GET /api/posts/notices", "GET /api/posts/popular",
                "GET /api/members/{id}/posts",
                "GET /api/attachments/{id}", "GET /api/tags", // docs/42·59
                "POST /api/auth/password-reset", "POST /api/auth/password-reset/confirm",
                "POST /api/auth/email-verification/confirm", "POST /api/auth/email-change/confirm");
    }
}
