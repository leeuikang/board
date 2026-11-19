package org.board.post;

import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.post.domain.Post;
import org.board.post.domain.PostLike;
import org.board.post.repository.PostLikeRepository;
import org.board.post.repository.PostRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.PageRequest;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 PostgreSQL에서만 확인할 수 있는 것: Flyway 스키마와 엔티티 일치(ddl-auto=validate),
 * ON DELETE CASCADE, text 컬럼 검색. Docker가 없으면 건너뛴다.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class PostPostgresTest {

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

    private Post savePost(String email, String title, String content) {
        Member member = memberRepository.save(new Member(email, "pw", "회원"));
        return postRepository.save(new Post(title, content, member));
    }

    @Test
    void 글을_지우면_댓글과_좋아요가_DB의_CASCADE로_함께_지워진다() {
        Post post = savePost("cascade@example.com", "제목", "본문");
        Member member = post.getMember();
        commentRepository.save(new Comment(post, "댓글", member));
        postLikeRepository.save(new PostLike(post, member));

        postRepository.deleteById(post.getId());

        assertThat(commentRepository.count()).isZero();
        assertThat(postLikeRepository.count()).isZero();
    }

    @Test
    void 검색은_대소문자를_무시하고_본문_뒷부분도_찾는다() {
        String longTail = "가".repeat(5000) + " NeedleWord";
        savePost("search1@example.com", "제목", longTail);

        assertThat(postRepository.search("needleword", PageRequest.of(0, 10)).getTotalElements()).isEqualTo(1);
        assertThat(postRepository.search("TITLE-없음", PageRequest.of(0, 10)).getTotalElements()).isZero();
    }

    @Test
    void 검색어의_와일드카드는_이스케이프된_문자로만_일치한다() {
        savePost("search2@example.com", "퍼센트", "할인 100% 행사");
        savePost("search2b@example.com", "일반", "할인 100원 행사");

        // 서비스가 '%'를 '!%'로 이스케이프해서 넘긴다
        assertThat(postRepository.search("100!%", PageRequest.of(0, 10)).getTotalElements()).isEqualTo(1);
    }
}
