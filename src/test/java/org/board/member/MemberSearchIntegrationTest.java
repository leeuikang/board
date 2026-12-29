package org.board.member;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 회원 검색(docs/58). 다른 테스트와 DB를 같이 쓰므로 테스트마다 다른 닉네임을 쓴다. */
@SpringBootTest
@AutoConfigureMockMvc
class MemberSearchIntegrationTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    EntityManagerFactory entityManagerFactory;

    private record User(long id, MockHttpSession session) {
    }

    private User signUp(String email, String nickname, boolean verified) throws Exception {
        mockMvc.perform(post("/api/members").contentType(MediaType.APPLICATION_JSON).content("""
                {"email": "%s", "password": "password1", "nickname": "%s"}
                """.formatted(email, nickname))).andExpect(status().isCreated());
        if (verified) {
            MemberFixtures.verifyEmail(jdbcTemplate, email);
        }
        MockHttpSession session = (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        return new User(jdbcTemplate.queryForObject("select id from member where email = ?", Long.class, email),
                session);
    }

    private User user(String email, String nickname) throws Exception {
        return signUp(email, nickname, true);
    }

    private ResultActions search(User user, String q) throws Exception {
        return mockMvc.perform(get("/api/members").param("q", q).session(user.session()));
    }

    private void expectNicknames(User user, String q, String... nicknames) throws Exception {
        ResultActions result = search(user, q).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(nicknames.length));
        if (nicknames.length > 0) {
            result.andExpect(jsonPath("$[*].nickname", contains(nicknames)));
        }
    }

    private void block(User blocker, User target) throws Exception {
        mockMvc.perform(post("/api/members/" + target.id() + "/block").session(blocker.session()))
                .andExpect(status().isNoContent());
    }

    @Test
    void 똑같은_것_앞부분이_같은_것_나머지_순으로_대소문자_없이_찾는다() throws Exception {
        User me = user("me@ms-order.com", "검색하는이");
        user("1@ms-order.com", "aaZorder");
        user("2@ms-order.com", "zorderB");
        user("3@ms-order.com", "ZorderA");
        user("4@ms-order.com", "zOrder");
        user("5@ms-order.com", "상관없음");

        expectNicknames(me, " ZORDER ", "zOrder", "ZorderA", "zorderB", "aaZorder"); // 앞뒤 공백은 뺀다
        expectNicknames(me, "그런닉네임없음");
        mockMvc.perform(get("/api/members").param("q", "zorder").param("size", "2").session(me.session()))
                .andExpect(jsonPath("$[*].nickname", contains("zOrder", "ZorderA")));
    }

    @Test
    void size를_빼면_10명까지_나온다() throws Exception {
        User me = user("me@ms-default.com", "검색하는이");
        for (int i = 0; i < 11; i++) {
            user(i + "@ms-default.com", "기본개수");
        }

        search(me, "기본개수").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(10));
    }

    @Test
    void 응답은_id_닉네임_이미지_주소뿐이고_같은_닉네임은_모두_나온다() throws Exception {
        User me = user("me@ms-shape.com", "검색하는이");
        User first = user("1@ms-shape.com", "쌍둥이모양");
        User second = user("2@ms-shape.com", "쌍둥이모양");
        byte[] gif = {'G', 'I', 'F', '8', '9', 'a', 0, 0};
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/members/me/profile-image")
                .file(new MockMultipartFile("file", "a.gif", "image/gif", gif)).session(second.session()))
                .andExpect(status().isOk());

        search(me, "쌍둥이").andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains((int) first.id(), (int) second.id())))
                .andExpect(jsonPath("$[0].length()").value(3))
                .andExpect(jsonPath("$[0].profileImageUrl").value(nullValue()))
                .andExpect(jsonPath("$[1].profileImageUrl").isNotEmpty());
    }

    @Test
    void 와일드카드도_글자_그대로_찾는다() throws Exception {
        User me = user("me@ms-escape.com", "검색하는이");
        user("1@ms-escape.com", "특수%퍼");
        user("2@ms-escape.com", "특수_밑");
        user("3@ms-escape.com", "특수!느");
        user("4@ms-escape.com", "특수글자");

        expectNicknames(me, "특수%", "특수%퍼");
        expectNicknames(me, "특수_", "특수_밑");
        expectNicknames(me, "특수!", "특수!느");
        user("5@ms-escape.com", "가%순위");
        user("6@ms-escape.com", "%순위나");
        expectNicknames(me, "%순위", "%순위나", "가%순위"); // 앞부분 일치를 가릴 때도 글자 그대로 본다
    }

    @Test
    void 잘못된_요청은_400_로그인하지_않으면_401이다() throws Exception {
        User me = user("me@ms-errors.com", "검색하는이");

        mockMvc.perform(get("/api/members").session(me.session())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("q: 검색어는 필수입니다."));
        search(me, "   ").andExpect(status().isBadRequest());
        search(me, "가".repeat(20)).andExpect(status().isOk());
        search(me, "가".repeat(21)).andExpect(status().isBadRequest());
        search(me, "가".repeat(20) + " ").andExpect(status().isBadRequest()); // 길이는 공백을 빼기 전에 센다
        for (String size : new String[]{"1", "20"}) {
            mockMvc.perform(get("/api/members").param("q", "가").param("size", size).session(me.session()))
                    .andExpect(status().isOk());
        }
        for (String size : new String[]{"0", "21", "abc"}) {
            mockMvc.perform(get("/api/members").param("q", "가").param("size", size).session(me.session()))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(get("/api/members").param("q", "가")).andExpect(status().isUnauthorized());
    }

    @Test
    void 나와_탈퇴한_회원은_나오지_않고_이메일로는_찾을_수_없다() throws Exception {
        User me = user("me@ms-exclude.com", "제외확인나");
        User gone = user("gone@ms-exclude.com", "제외확인탈퇴");
        user("other@ms-exclude.com", "제외확인남");
        mockMvc.perform(delete("/api/members/me").session(gone.session()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\": \"password1\"}")).andExpect(status().isNoContent());

        expectNicknames(me, "제외확인", "제외확인남");
        search(me, "탈퇴한 회원").andExpect(jsonPath("$[?(@.id == " + gone.id() + ")]", empty()));
        expectNicknames(me, "ms-exclude.com");
    }

    @Test
    void 내가_차단한_회원은_빠지고_나를_차단한_회원과_정지_미인증_회원은_그대로_나온다() throws Exception {
        User me = user("me@ms-block.com", "검색하는이");
        User blocked = user("1@ms-block.com", "차단확인가");
        User blocker = user("2@ms-block.com", "차단확인나");
        User suspended = user("3@ms-block.com", "차단확인다");
        signUp("4@ms-block.com", "차단확인라", false);
        block(me, blocked);
        block(blocker, me);
        jdbcTemplate.update("update member set suspended = true where id = ?", suspended.id());

        expectNicknames(me, "차단확인", "차단확인나", "차단확인다", "차단확인라");
        search(me, "차단확인").andExpect(jsonPath("$[*].length()", contains(3, 3, 3)));
        expectNicknames(suspended, "차단확인", "차단확인가", "차단확인나", "차단확인라"); // 정지 중에도 찾을 수 있다
    }

    @Test
    void 찾은_id로_멘션하고_쪽지를_보낼_수_있다() throws Exception {
        User me = user("me@ms-use.com", "검색하는이");
        User target = user("target@ms-use.com", "부를사람");
        String body = search(me, "부를사람").andReturn().getResponse().getContentAsString();
        String id = body.replaceAll("(?s)^\\[\\{\"id\":([0-9]+).*", "$1");

        mockMvc.perform(post("/api/posts").session(me.session()).contentType(MediaType.APPLICATION_JSON).content("""
                {"board": "FREE", "title": "제목", "content": "@부를사람", "mentionIds": [%s]}
                """.formatted(id))).andExpect(status().isCreated());
        mockMvc.perform(post("/api/messages").session(me.session()).contentType(MediaType.APPLICATION_JSON).content("""
                {"recipientId": %s, "content": "안녕하세요"}
                """.formatted(id))).andExpect(status().isCreated());

        mockMvc.perform(get("/api/members/me/notifications").session(target.session()))
                .andExpect(jsonPath("$.content[0].type").value("MENTION"));
        mockMvc.perform(get("/api/members/me/messages/received").session(target.session()))
                .andExpect(jsonPath("$.content[0].content").value("안녕하세요"));
    }

    @Test
    void 쿼리_수는_결과_수와_상관없이_같다() throws Exception {
        User me = user("me@ms-query.com", "검색하는이");
        user("0@ms-query.com", "쿼리확인하나");
        for (int i = 1; i <= 4; i++) {
            user(i + "@ms-query.com", "쿼리확인여럿");
        }

        assertThat(queryCount(me, "쿼리확인", 5)).isEqualTo(queryCount(me, "쿼리확인하나", 1));
    }

    private long queryCount(User user, String q, int expected) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            search(user, q).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(expected));
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }
}
