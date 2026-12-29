package org.board.post;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import org.board.member.MemberFixtures;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 태그(docs/59). 다른 테스트와 DB를 같이 쓰므로 테스트마다 다른 태그를 쓴다. */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
class PostTagIntegrationTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    EntityManagerFactory entityManagerFactory;

    /** 작성·수정 속도 제한(docs/20)에 걸리지 않게 관리자로 쓴다. 제한은 아래에서 일반 회원으로 따로 본다. */
    private MockHttpSession admin(String email) throws Exception {
        MockHttpSession session = user(email);
        jdbcTemplate.update("update member set role = 'ADMIN' where email = ?", email);
        return session;
    }

    private MockHttpSession user(String email) throws Exception {
        mockMvc.perform(post("/api/members").contentType(MediaType.APPLICATION_JSON).content("""
                {"email": "%s", "password": "password1", "nickname": "태그회원"}
                """.formatted(email))).andExpect(status().isCreated());
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    /** tagsJson이 null이면 tags를 보내지 않는다. */
    private ResultActions write(MockHttpServletRequestBuilder request, MockHttpSession session, String board,
                                String title, String tagsJson) throws Exception {
        return mockMvc.perform(request.session(session).contentType(MediaType.APPLICATION_JSON).content("""
                {"board": "%s", "title": "%s", "content": "본문"%s}
                """.formatted(board, title, tagsJson == null ? "" : ", \"tags\": " + tagsJson)));
    }

    private int create(MockHttpSession session, String board, String title, String tagsJson) throws Exception {
        String body = write(post("/api/posts"), session, board, title, tagsJson)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private ResultActions update(MockHttpSession session, int id, String title, String tagsJson) throws Exception {
        return write(put("/api/posts/" + id), session, "FREE", title, tagsJson);
    }

    private List<String> tagsOf(int id) throws Exception {
        return read(get("/api/posts/" + id), "$.tags");
    }

    private <T> T read(MockHttpServletRequestBuilder request, String path) throws Exception {
        return JsonPath.read(mockMvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), path);
    }

    private List<Integer> listIds(MockHttpServletRequestBuilder request) throws Exception {
        return read(request, "$.content[*].id");
    }

    @Test
    void 붙인_순서로_나오고_소문자로_정리해_같은_것은_하나만_남는다() throws Exception {
        MockHttpSession me = admin("me@tag-create.com");

        write(post("/api/posts"), me, "FREE", "글", "[\" JPA \", \"스프링_부트-3\", \"jpa\", \"Alpha\"]")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tags", contains("jpa", "스프링_부트-3", "alpha")));
        assertThat(tagsOf(create(me, "FREE", "글", "[\"zeta\", \"alpha\"]"))).containsExactly("zeta", "alpha");
        assertThat(tagsOf(create(me, "FREE", "글", null))).isEmpty();
        assertThat(tagsOf(create(me, "FREE", "글", "null"))).isEmpty();
    }

    @Test
    void 태그_수_길이_글자가_틀리면_작성도_수정도_400이다() throws Exception {
        MockHttpSession me = admin("me@tag-invalid.com");
        int id = create(me, "FREE", "글", "[\"그대로\"]");
        List<String> invalid = List.of("[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\"]", "[\"a\",\"a\",\"a\",\"a\",\"a\",\"a\"]",
                "[\"\"]", "[\"  \"]", "[null]", "[\"" + "가".repeat(21) + "\"]", "[\"두 단어\"]", "[\"#spring\"]",
                "[\"c++\"]", "[\"a,b\"]", "[\"😀\"]");
        for (String tags : invalid) {
            write(post("/api/posts"), me, "FREE", "글", tags).andExpect(status().isBadRequest());
            update(me, id, "글", tags).andExpect(status().isBadRequest());
        }
        assertThat(tagsOf(id)).containsExactly("그대로");

        // 한도에 딱 맞으면 된다. 길이는 공백을 뺀 뒤에 센다
        String longest = "가".repeat(20);
        assertThat(tagsOf(create(me, "FREE", "글", "[\" " + longest + " \",\"b\",\"c\",\"d\",\"e\"]")))
                .containsExactly(longest, "b", "c", "d", "e");
        // 소문자로 바꾸면 결합 문자가 붙는 글자와 두 글자로 세는 글자도 저장되고, 받은 태그를 그대로 다시 보낼 수 있다
        String wide = "𠮷".repeat(20);
        int special = create(me, "FREE", "글", "[\"" + "İ".repeat(20) + "\", \"" + wide + "\"]");
        assertThat(tagsOf(special)).containsExactly("i".repeat(20), wide);
        update(me, special, "새 제목", "[\"" + "i".repeat(20) + "\", \"" + wide + "\"]").andExpect(status().isOk());
    }

    @Test
    void 수정에서_빼면_그대로_보내면_바뀌고_빈_배열이면_모두_떼어진다() throws Exception {
        MockHttpSession me = admin("me@tag-update.com");
        int id = create(me, "FREE", "글", "[\"a\", \"b\"]");

        update(me, id, "새 제목", null).andExpect(status().isOk()).andExpect(jsonPath("$.tags", contains("a", "b")));
        // 겹치는 태그가 있어도 되고, 순서만 바꿀 수도 있다
        update(me, id, "새 제목", "[\"C\", \"b\"]").andExpect(status().isOk())
                .andExpect(jsonPath("$.tags", contains("c", "b")));
        update(me, id, "새 제목", "[\"b\", \"c\"]").andExpect(status().isOk());
        assertThat(tagsOf(id)).containsExactly("b", "c");
        update(me, id, "새 제목", "[]").andExpect(status().isOk()).andExpect(jsonPath("$.tags").isEmpty());
        assertThat(tagsOf(id)).isEmpty();
    }

    @Test
    void 태그만_바꾼_수정은_이력_editedAt_updatedAt_속도_제한과_무관하다() throws Exception {
        MockHttpSession me = user("me@tag-revision.com");
        int id = create(me, "FREE", "글", "[\"처음\"]");
        String updatedAt = read(get("/api/posts/" + id), "$.updatedAt");

        for (int i = 0; i < 8; i++) { // 글 수정 한도(1분에 5번)보다 많이
            update(me, id, "글", "[\"태그" + i + "\"]").andExpect(status().isOk());
        }

        mockMvc.perform(get("/api/posts/" + id)).andExpect(jsonPath("$.editedAt").value(nullValue()))
                .andExpect(jsonPath("$.updatedAt").value(updatedAt))
                .andExpect(jsonPath("$.tags", contains("태그7")));
        mockMvc.perform(get("/api/posts/" + id + "/revisions").session(me))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void 신고가_처리되지_않은_글은_태그도_바꿀_수_없다() throws Exception {
        MockHttpSession me = admin("me@tag-reported.com");
        int id = create(me, "FREE", "글", "[\"신고전\"]");
        mockMvc.perform(post("/api/posts/" + id + "/reports").session(user("reporter@tag-reported.com"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"SPAM\"}"))
                .andExpect(status().is2xxSuccessful());

        update(me, id, "글", "[\"바꿈\"]").andExpect(status().isConflict());
        assertThat(tagsOf(id)).containsExactly("신고전");
    }

    @Test
    void 태그가_정확히_같은_글만_나오고_다른_조건과_함께_쓸_수_있다() throws Exception {
        MockHttpSession me = admin("me@tag-filter.com");
        int first = create(me, "FREE", "사과 이야기", "[\"필터\", \"filter\"]");
        int second = create(me, "QNA", "바나나 이야기", "[\"Filter\"]");
        create(me, "FREE", "filter 필터", "[\"필터링\"]"); // 앞부분만 같은 태그, 제목에만 있는 글자
        mockMvc.perform(post("/api/posts/" + first + "/likes").session(me)).andExpect(status().isNoContent());

        assertThat(listIds(get("/api/posts").param("tag", " FILTER "))).containsExactly(second, first);
        assertThat(listIds(get("/api/posts").param("tag", "필터"))).containsExactly(first);
        assertThat(listIds(get("/api/posts").param("tag", "filter").param("sort", "likes")))
                .containsExactly(first, second);
        assertThat(listIds(get("/api/posts").param("tag", "filter").param("board", "QNA"))).containsExactly(second);
        assertThat(listIds(get("/api/posts").param("tag", "filter").param("keyword", "사과"))).containsExactly(first);
        assertThat(listIds(get("/api/posts").param("tag", "filter").param("board", "QNA").param("keyword", "사과")))
                .isEmpty();
        mockMvc.perform(get("/api/posts").param("tag", "filter").param("size", "1"))
                .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.totalPages").value(2));

        mockMvc.perform(get("/api/posts").param("tag", "없는태그")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        Integer all = read(get("/api/posts"), "$.totalElements");
        Integer blank = read(get("/api/posts").param("tag", " "), "$.totalElements");
        assertThat(blank).isEqualTo(all).isGreaterThanOrEqualTo(3);
        mockMvc.perform(get("/api/posts").param("tag", "a".repeat(21))).andExpect(status().isBadRequest());
        // 검색어는 태그를 찾지 않는다
        assertThat(listIds(get("/api/posts").param("keyword", "필터링"))).isEmpty();
    }

    @Test
    void 관리자_전용_게시판_차단_숨긴_글_조건이_그대로_적용된다() throws Exception {
        MockHttpSession writer = admin("writer@tag-visible.com");
        MockHttpSession blocker = user("blocker@tag-visible.com");
        MockHttpSession stranger = user("stranger@tag-visible.com");
        int notice = create(writer, "NOTICE", "공지", "[\"보이나\"]");
        int free = create(writer, "FREE", "글", "[\"보이나\"]");
        int hidden = create(writer, "FREE", "숨긴 글", "[\"보이나\"]");
        jdbcTemplate.update("update post set hidden_at = current_timestamp where id = ?", hidden);
        long writerId = jdbcTemplate.queryForObject("select id from member where email = 'writer@tag-visible.com'",
                Long.class);
        mockMvc.perform(post("/api/members/" + writerId + "/block").session(blocker))
                .andExpect(status().isNoContent());

        assertThat(listIds(get("/api/posts").param("tag", "보이나"))).containsExactly(free);
        assertThat(listIds(get("/api/posts").param("tag", "보이나").param("board", "NOTICE"))).containsExactly(notice);
        assertThat(listIds(get("/api/posts").param("tag", "보이나").session(blocker))).isEmpty();
        assertThat(listIds(get("/api/posts").param("tag", "보이나").param("board", "NOTICE").session(blocker)))
                .containsExactly(notice);
        // 태그 목록도 공지·숨긴 글은 세지 않고, 차단은 보지 않는다
        for (MockHttpServletRequestBuilder request : List.of(get("/api/tags"), get("/api/tags").session(blocker))) {
            mockMvc.perform(request.param("q", "보이나")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].postCount").value(1));
        }

        // 숨긴 글의 태그는 작성자·관리자에게만 보인다
        assertThat(tagsOf(hidden)).isEmpty();
        assertThat(this.<List<String>>read(get("/api/posts/" + hidden).session(stranger), "$.tags")).isEmpty();
        assertThat(this.<List<String>>read(get("/api/posts/" + hidden).session(writer), "$.tags"))
                .containsExactly("보이나");
        assertThat(this.<List<String>>read(get("/api/posts/" + hidden).session(admin("admin@tag-visible.com")),
                "$.tags")).containsExactly("보이나");
    }

    @Test
    void 태그_목록은_글이_많은_순이고_q로_시작하는_것만_찾는다() throws Exception {
        MockHttpSession me = admin("me@tag-list.com");
        create(me, "FREE", "글", "[\"tl_나\", \"tl_가\", \"tl_many\"]");
        create(me, "FREE", "글", "[\"tl_many\", \"tlx\"]");

        mockMvc.perform(get("/api/tags").param("q", " TL_ ")).andExpect(status().isOk()) // _는 글자 그대로
                .andExpect(jsonPath("$[*].name", contains("tl_many", "tl_가", "tl_나")))
                .andExpect(jsonPath("$[*].postCount", contains(2, 1, 1)));
        mockMvc.perform(get("/api/tags").param("q", "tl_").param("size", "1"))
                .andExpect(jsonPath("$[*].name", contains("tl_many")));
        mockMvc.perform(get("/api/tags").param("q", "_many")).andExpect(jsonPath("$").isEmpty());
        mockMvc.perform(get("/api/tags").param("q", "%")).andExpect(jsonPath("$").isEmpty());

        // q가 없거나 비어 있으면 모든 태그에서 10개까지
        create(me, "FREE", "글", "[\"tl1\", \"tl2\", \"tl3\", \"tl4\", \"tl5\"]");
        create(me, "FREE", "글", "[\"tl6\", \"tl7\", \"tl8\", \"tl9\", \"tl10\"]");
        mockMvc.perform(get("/api/tags")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(10));
        mockMvc.perform(get("/api/tags").param("q", "")).andExpect(jsonPath("$.length()").value(10));

        mockMvc.perform(get("/api/tags").param("size", "20")).andExpect(status().isOk());
        mockMvc.perform(get("/api/tags").param("size", "0")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/tags").param("size", "21")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/tags").param("q", "a".repeat(21))).andExpect(status().isBadRequest());
    }

    @Test
    void 글_목록을_돌려주는_모든_API에_태그가_나오고_쿼리는_글_수와_무관하다() throws Exception {
        MockHttpSession me = admin("me@tag-lists.com");
        long myId = jdbcTemplate.queryForObject("select id from member where email = 'me@tag-lists.com'", Long.class);
        List<String> urls = List.of("/api/posts", "/api/posts?board=FREE", "/api/posts?keyword=목록태그",
                "/api/posts?tag=목록태그", "/api/posts/popular", "/api/posts/notices",
                "/api/members/" + myId + "/posts", "/api/members/me/posts", "/api/members/me/bookmarks");
        List<Long> few = new ArrayList<>();
        List<Long> many = new ArrayList<>();
        // 다른 테스트의 글이 섞이지 않게 이 글들만 위로 온다: 최신 글, 좋아요 있는 글, 방금 고정한 글
        int id = listedPost(me);
        for (String url : urls) {
            few.add(queryCount(url, me));
            String body = mockMvc.perform(get(url).session(me)).andReturn().getResponse().getContentAsString();
            List<List<String>> tags = JsonPath.read(body, "$..[?(@.id == " + id + ")].tags");
            assertThat(tags).as(url).containsExactly(List.of("목록태그", "둘째"));
        }
        for (int i = 0; i < 2; i++) {
            listedPost(me);
        }
        for (String url : urls) {
            many.add(queryCount(url, me));
        }
        assertThat(many).isEqualTo(few);
        jdbcTemplate.update("update post set pinned_at = null where member_id = ?", myId);
    }

    private int listedPost(MockHttpSession me) throws Exception {
        int id = create(me, "FREE", "목록태그", "[\"목록태그\", \"둘째\"]");
        mockMvc.perform(post("/api/posts/" + id + "/likes").session(me)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/posts/" + id + "/bookmarks").session(me)).andExpect(status().isNoContent());
        mockMvc.perform(put("/api/admin/posts/" + id + "/pin").session(me)).andExpect(status().isNoContent());
        return id;
    }

    private long queryCount(String url, MockHttpSession session) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        mockMvc.perform(get(url).session(session)).andExpect(status().isOk());
        return statistics.getPrepareStatementCount();
    }

    @Test
    void 상세의_쿼리_수는_태그_수와_무관하다() throws Exception {
        MockHttpSession me = admin("me@tag-detail.com");
        int one = create(me, "FREE", "글", "[\"a\"]");
        int five = create(me, "FREE", "글", "[\"a\", \"b\", \"c\", \"d\", \"e\"]");

        assertThat(queryCount("/api/posts/" + five, me)).isEqualTo(queryCount("/api/posts/" + one, me));
    }

    @Test
    void 글을_지우면_태그도_지워지고_임시_글은_태그_없이_게시된다() throws Exception {
        MockHttpSession me = admin("me@tag-delete.com");
        int id = create(me, "FREE", "글", "[\"지울태그\"]");
        mockMvc.perform(delete("/api/posts/" + id).session(me)).andExpect(status().isNoContent());
        assertThat(jdbcTemplate.queryForObject("select count(*) from post_tag where post_id = ?", Long.class, id))
                .isZero();

        String draft = write(post("/api/drafts"), me, "FREE", "임시", "[\"임시태그\"]")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        mockMvc.perform(post("/api/drafts/" + JsonPath.read(draft, "$.id") + "/publish").session(me))
                .andExpect(status().is2xxSuccessful()).andExpect(jsonPath("$.tags").isEmpty());
    }

    @Test
    void 같은_글의_태그를_동시에_바꾸거나_지워도_500이_없고_한쪽의_태그만_남는다() throws Exception {
        MockHttpSession me = admin("me@tag-race.com");
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            for (int round = 0; round < 20; round++) {
                int id = create(me, "FREE", "글", "[\"처음\", \"공통\"]");
                boolean withDelete = round % 2 == 1;
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> updates = new ArrayList<>();
                for (String tags : List.of("[\"공통\", \"왼쪽\"]", "[\"오른쪽\", \"공통\"]")) {
                    updates.add(executor.submit(() -> {
                        start.await();
                        return update(me, id, "글", tags).andReturn().getResponse().getStatus();
                    }));
                }
                Future<Integer> deletion = executor.submit(() -> {
                    start.await();
                    return !withDelete ? 204 : mockMvc.perform(delete("/api/posts/" + id).session(me))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                for (Future<Integer> update : updates) {
                    assertThat(update.get(10, TimeUnit.SECONDS)).as("round %d", round)
                            .isIn(withDelete ? List.of(200, 404) : List.of(200));
                }
                assertThat(deletion.get(10, TimeUnit.SECONDS)).isEqualTo(204);
                List<String> left = jdbcTemplate.queryForList("select name from post_tag where post_id = ? order by id",
                        String.class, id);
                if (withDelete) {
                    assertThat(left).as("round %d", round).isEmpty();
                } else {
                    assertThat(left).as("round %d", round)
                            .isIn(List.of("공통", "왼쪽"), List.of("오른쪽", "공통"));
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
