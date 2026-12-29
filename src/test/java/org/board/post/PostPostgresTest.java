package org.board.post;

import org.board.board.domain.Board;
import org.board.board.repository.BoardRepository;
import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.post.domain.Bookmark;
import org.board.post.domain.Post;
import org.board.post.domain.PostSort;
import org.board.post.domain.PostLike;
import org.board.post.domain.PostTag;
import org.board.post.dto.PostSummaryResponse;
import org.board.post.dto.TagResponse;
import org.board.post.repository.BookmarkRepository;
import org.board.post.repository.PostLikeRepository;
import org.board.post.repository.PostRepository;
import org.board.post.repository.PostTagRepository;
import org.board.post.repository.ViewerReaction;
import org.board.post.service.PostService;
import org.board.post.service.TagService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 PostgreSQL에서만 확인할 수 있는 것: Flyway 스키마와 엔티티 일치(ddl-auto=validate),
 * ON DELETE CASCADE, text 컬럼 검색, 목록의 좋아요·스크랩 읽기(docs/50), 태그(docs/59). Docker가 없으면 건너뛴다.
 * 테스트끼리 DB를 같이 쓰므로 전체 개수가 아니라 각 테스트가 만든 데이터만 확인한다.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class PostPostgresTest {

    @Autowired
    BoardRepository boardRepository;

    private Board free() {
        return boardRepository.findByCode("FREE").orElseThrow();
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    MemberRepository memberRepository;

    @Autowired
    PostRepository postRepository;

    @Autowired
    CommentRepository commentRepository;

    @Autowired
    PostLikeRepository postLikeRepository;

    @Autowired
    BookmarkRepository bookmarkRepository;

    @Autowired
    PostService postService;

    @Autowired
    PostTagRepository postTagRepository;

    @Autowired
    TagService tagService;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private Post savePost(String email, String title, String content) {
        Member member = memberRepository.save(new Member(email, "pw", "회원"));
        return postRepository.save(new Post(title, content, member, free()));
    }

    private long searchCount(String keyword) {
        return postService.findAll(null, null, keyword, null, PostSort.LATEST, 0, 10).totalElements();
    }

    @Test
    void 글을_지우면_댓글과_좋아요가_DB의_CASCADE로_함께_지워진다() {
        Post post = savePost("cascade@example.com", "제목", "본문");
        Member member = post.getMember();
        commentRepository.save(new Comment(post, "댓글", member));
        postLikeRepository.save(new PostLike(post, member));

        postRepository.deleteById(post.getId());

        assertThat(jdbcTemplate.queryForObject("select count(*) from comment where post_id = ?",
                Long.class, post.getId())).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from post_like where post_id = ?",
                Long.class, post.getId())).isZero();
    }

    @Test
    void 글을_지우면_답글이_달린_삭제_표시된_댓글도_함께_지워진다() {
        Post post = savePost("reply-cascade@example.com", "제목", "본문");
        Member member = post.getMember();
        Comment parent = commentRepository.save(new Comment(post, "부모", member));
        commentRepository.save(new Comment(post, "답글", member, parent));
        parent.markDeleted();
        commentRepository.flush();

        postRepository.deleteById(post.getId());

        assertThat(jdbcTemplate.queryForObject("select count(*) from comment where post_id = ?",
                Long.class, post.getId())).isZero();
    }

    @Test
    void 검색은_대소문자를_무시하고_본문_뒷부분도_찾는다() {
        String longTail = "가".repeat(5000) + " NeedleWord";
        savePost("search1@example.com", "제목", longTail);

        assertThat(searchCount("needleword")).isEqualTo(1);
        assertThat(searchCount("NEEDLEWORD")).isEqualTo(1);
    }

    @Test
    void 검색어의_와일드카드와_이스케이프_문자는_글자_그대로_찾는다() {
        savePost("search2@example.com", "퍼센트", "할인 100% 행사");
        savePost("search2b@example.com", "일반", "할인 100원 행사");
        savePost("search3@example.com", "밑줄", "snake_case");
        savePost("search3b@example.com", "밑줄 아님", "snakeXcase");
        savePost("search4@example.com", "느낌표", "wow!yes");

        // 서비스가 이스케이프해서 넘기므로 %, _, ! 모두 그 글자로만 일치한다
        assertThat(searchCount("100%")).isEqualTo(1);
        assertThat(searchCount("snake_case")).isEqualTo(1);
        assertThat(searchCount("wow!yes")).isEqualTo(1);
    }

    @Test
    void 로그인한_목록은_좋아요와_스크랩을_한_쿼리로_따로_읽는다() {
        Post liked = savePost("reaction-writer1@example.com", "좋아요한 글", "본문");
        Post bookmarked = savePost("reaction-writer2@example.com", "스크랩한 글", "본문");
        Member reader = memberRepository.save(new Member("reaction-reader@example.com", "pw", "독자"));
        postLikeRepository.save(new PostLike(liked, reader));
        bookmarkRepository.save(new Bookmark(bookmarked, reader));

        // select 절의 case when exists가 PostgreSQL에서도 boolean으로 읽히는지(docs/50)
        assertThat(postRepository.findViewerReactions(reader.getEmail(), List.of(liked.getId(), bookmarked.getId())))
                .containsExactlyInAnyOrder(new ViewerReaction(liked.getId(), true, false),
                        new ViewerReaction(bookmarked.getId(), false, true));
    }

    @Test
    void 태그로_거르고_세고_글을_지우면_함께_지워진다() {
        Post first = savePost("tag1@example.com", "태그 글", "본문");
        Post second = savePost("tag2@example.com", "태그 글", "본문");
        postTagRepository.saveAll(List.of(new PostTag(first, "pg_a"), new PostTag(first, "pg_b"),
                new PostTag(second, "pg_b")));

        // 태그 조건이 없을 때(null)의 타입 추론은 위 검색 테스트가 함께 확인한다(docs/59)
        assertThat(postService.findAll(null, "FREE", null, "PG_A", PostSort.LATEST, 0, 10).content())
                .extracting(PostSummaryResponse::id).containsExactly(first.getId());
        assertThat(postService.findAll(null, null, "태그", "pg_b", PostSort.LATEST, 0, 10).totalElements()).isEqualTo(2);
        assertThat(tagService.findAll("pg_", 10))
                .containsExactly(new TagResponse("pg_b", 2), new TagResponse("pg_a", 1));

        postRepository.deleteById(first.getId());
        assertThat(postTagRepository.findNamesByPostId(first.getId())).isEmpty();
    }
}
