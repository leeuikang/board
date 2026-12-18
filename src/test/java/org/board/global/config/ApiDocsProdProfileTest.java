package org.board.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * prod 프로필에서는 API 문서를 끈다(docs/19). 실제 application-prod.properties를 읽고, DB 접속 정보만 H2로 바꿔 띄운다.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:api-docs-prod;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        // prod는 SMTP 설정이 필수다(docs/28). 시작할 때 연결하지 않으므로 아무 주소나 둔다
        "spring.mail.host=localhost",
        "spring.mail.username=test",
        "spring.mail.password=test",
        "board.mail.from=no-reply@test.com",
        "board.frontend.base-url=https://app.test.com",
        // prod는 첨부 저장 폴더가 필수다(docs/43)
        "board.attachment.dir=build/test-attachments"
})
@AutoConfigureMockMvc
@ActiveProfiles("prod")
class ApiDocsProdProfileTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void prod_프로필에서는_문서_경로가_404다() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
        mockMvc.perform(get("/swagger-ui.html")).andExpect(status().isNotFound());
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
    }

    @Test
    void prod_프로필에서도_다른_API는_그대로_동작한다() throws Exception {
        mockMvc.perform(get("/api/posts")).andExpect(status().isOk());
        mockMvc.perform(get("/api/members/me")).andExpect(status().isUnauthorized());
    }
}
