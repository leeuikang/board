package org.board.post.repository;

import org.board.post.domain.PostTag;
import org.board.post.dto.TagResponse;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public interface PostTagRepository extends JpaRepository<PostTag, Long> {

    /** 글의 태그 이름, 붙인 순. */
    @Query("select t.name from PostTag t where t.post.id = :postId order by t.id")
    List<String> findNamesByPostId(@Param("postId") Long postId);

    List<PostTag> findByPostIdInOrderByIdAsc(Collection<Long> postIds);

    /** 글 목록용. 글 id별 태그 이름(붙인 순)이고 태그가 없는 글은 빠진다. 글 수와 무관하게 많아야 한 번 읽는다. */
    default Map<Long, List<String>> findNamesByPostIds(Collection<Long> postIds) {
        if (postIds.isEmpty()) {
            return Map.of();
        }
        return findByPostIdInOrderByIdAsc(postIds).stream().collect(Collectors.groupingBy(
                t -> t.getPost().getId(), Collectors.mapping(PostTag::getName, Collectors.toList())));
    }

    /** 글을 잠근 채로 부른다. */
    @Modifying
    @Query("delete from PostTag t where t.post.id = :postId")
    void deleteByPostId(@Param("postId") Long postId);

    /**
     * prefix로 시작하는 태그와 글 수, 글이 많은 순(같으면 이름순). 전체 글 목록(docs/23)처럼 관리자만 쓰는 게시판의 글과
     * 숨긴 글(docs/33)은 세지 않는다. 와일드카드는 '!'로 이스케이프해서 넘긴다. 개수는 Pageable로 준다.
     */
    @Query("""
            select new org.board.post.dto.TagResponse(t.name, count(t))
            from PostTag t
            where t.name like concat(:prefix, '%') escape '!'
              and t.post.board.adminOnly = false and t.post.hiddenAt is null
            group by t.name
            order by count(t) desc, t.name asc
            """)
    List<TagResponse> findPopular(@Param("prefix") String prefix, Pageable pageable);
}
