package org.board.comment.repository;

import org.board.comment.domain.Comment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CommentRepository extends JpaRepository<Comment, Long> {

    @EntityGraph(attributePaths = "member")
    List<Comment> findAllByPostIdOrderByIdAsc(Long postId);

    @EntityGraph(attributePaths = "post")
    Page<Comment> findByMemberEmail(String email, Pageable pageable);
}
