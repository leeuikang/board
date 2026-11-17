package org.board.post.repository;

import org.board.post.domain.Post;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PostRepository extends JpaRepository<Post, Long> {

    @Override
    @EntityGraph(attributePaths = "member")
    Page<Post> findAll(Pageable pageable);

    @EntityGraph(attributePaths = "member")
    Page<Post> findByMemberEmail(String email, Pageable pageable);

    /**
     * 제목 또는 본문에 keyword가 포함된 글. 대소문자 무시, 와일드카드는 '!'로 이스케이프해서 넘긴다.
     * 본문은 @Lob(CLOB)이라 lower()에 바로 넣을 수 없어 문자열로 cast한다.
     */
    @EntityGraph(attributePaths = "member")
    @Query("""
            select p from Post p
            where lower(p.title) like lower(concat('%', :keyword, '%')) escape '!'
               or lower(cast(p.content as String)) like lower(concat('%', :keyword, '%')) escape '!'
            """)
    Page<Post> search(@Param("keyword") String keyword, Pageable pageable);
}
