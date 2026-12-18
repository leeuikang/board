package org.board.report.repository;

import org.board.report.domain.CommentReport;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface CommentReportRepository extends JpaRepository<CommentReport, Long> {

    boolean existsByCommentIdAndMemberId(Long commentId, Long memberId);

    /** 처리되지 않은 신고가 있으면 작성자의 수정·삭제를 막는다(docs/42). */
    long countByCommentIdAndDismissedAtIsNull(Long commentId);

    /** 이 댓글의 처리되지 않은 신고(docs/45). 승인·기각으로 처리되기 전에 읽는다. */
    @Query("""
            select new org.board.report.repository.PendingReport(r.member.id, r.reason, r.createdAt)
            from CommentReport r where r.comment.id = :commentId and r.dismissedAt is null
            """)
    List<PendingReport> findPendingByCommentId(@Param("commentId") Long commentId);

    /** 처리되지 않은 신고가 있는 댓글, 가장 최근 신고 순. 정렬은 쿼리에 고정되어 있으니 Pageable에 정렬을 넣지 않는다. */
    @Query(value = """
            select new org.board.report.repository.ReportedCommentRow(
                c.id, c.post.id, c.content, m.nickname, count(r), max(r.createdAt), c.hiddenAt)
            from CommentReport r join r.comment c join c.member m
            where r.dismissedAt is null
            group by c.id, c.post.id, c.content, m.nickname, c.hiddenAt
            order by max(r.createdAt) desc, c.id desc
            """,
            countQuery = "select count(distinct r.comment.id) from CommentReport r where r.dismissedAt is null")
    Page<ReportedCommentRow> findPendingGroupedByComment(Pageable pageable);

    @Query("""
            select new org.board.report.repository.CommentReportReasonCount(r.comment.id, r.reason, count(r))
            from CommentReport r
            where r.dismissedAt is null and r.comment.id in :commentIds
            group by r.comment.id, r.reason
            """)
    List<CommentReportReasonCount> countPendingByReason(@Param("commentIds") Collection<Long> commentIds);

    /** 자동 숨김 기준과 비교할 수(docs/33). {@link PostReportRepository#countPendingByMembersJoinedBefore}와 같다. */
    @Query("""
            select count(r) from CommentReport r
            where r.comment.id = :commentId and r.dismissedAt is null and r.member.createdAt <= :joinedBefore
            """)
    long countPendingByMembersJoinedBefore(@Param("commentId") Long commentId,
                                           @Param("joinedBefore") LocalDateTime joinedBefore);

    /** 벌크 갱신이라 auditing이 돌지 않으므로 수정 시각도 직접 넣는다. 영속성 컨텍스트는 비우지 않는다(호출한 쪽이 이어서 쓴다). */
    @Modifying(flushAutomatically = true)
    @Query("""
            update CommentReport r set r.dismissedAt = :now, r.updatedAt = :now
            where r.comment.id = :commentId and r.dismissedAt is null
            """)
    int dismissPendingByCommentId(@Param("commentId") Long commentId, @Param("now") LocalDateTime now);
}
