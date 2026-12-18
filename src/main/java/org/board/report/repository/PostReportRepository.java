package org.board.report.repository;

import org.board.report.domain.PostReport;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface PostReportRepository extends JpaRepository<PostReport, Long> {

    boolean existsByPostIdAndMemberId(Long postId, Long memberId);

    /** 처리되지 않은 신고가 있으면 작성자의 수정·삭제를 막는다(docs/42). */
    long countByPostIdAndDismissedAtIsNull(Long postId);

    /** 이 글의 처리되지 않은 신고(docs/45). 승인하면 신고가 글과 함께 지워지므로 지우기 전에 읽는다. */
    @Query("""
            select new org.board.report.repository.PendingReport(r.member.id, r.reason, r.createdAt)
            from PostReport r where r.post.id = :postId and r.dismissedAt is null
            """)
    List<PendingReport> findPendingByPostId(@Param("postId") Long postId);

    /** 처리되지 않은 신고가 있는 글, 가장 최근 신고 순. 정렬은 쿼리에 고정되어 있으니 Pageable에 정렬을 넣지 않는다. */
    @Query(value = """
            select new org.board.report.repository.ReportedPostRow(
                p.id, p.title, m.nickname, count(r), max(r.createdAt), p.hiddenAt)
            from PostReport r join r.post p join p.member m
            where r.dismissedAt is null
            group by p.id, p.title, m.nickname, p.hiddenAt
            order by max(r.createdAt) desc, p.id desc
            """,
            countQuery = "select count(distinct r.post.id) from PostReport r where r.dismissedAt is null")
    Page<ReportedPostRow> findPendingGroupedByPost(Pageable pageable);

    @Query("""
            select new org.board.report.repository.ReportReasonCount(r.post.id, r.reason, count(r))
            from PostReport r
            where r.dismissedAt is null and r.post.id in :postIds
            group by r.post.id, r.reason
            """)
    List<ReportReasonCount> countPendingByReason(@Param("postIds") Collection<Long> postIds);

    /**
     * 자동 숨김 기준과 비교할 수(docs/33): 처리되지 않은 신고 중 joinedBefore 이전에 가입한 회원의 신고.
     * 한 회원은 한 글을 한 번만 신고하므로 곧 회원 수다.
     */
    @Query("""
            select count(r) from PostReport r
            where r.post.id = :postId and r.dismissedAt is null and r.member.createdAt <= :joinedBefore
            """)
    long countPendingByMembersJoinedBefore(@Param("postId") Long postId,
                                           @Param("joinedBefore") LocalDateTime joinedBefore);

    /** 벌크 갱신이라 auditing이 돌지 않으므로 수정 시각도 직접 넣는다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update PostReport r set r.dismissedAt = :now, r.updatedAt = :now
            where r.post.id = :postId and r.dismissedAt is null
            """)
    int dismissPendingByPostId(@Param("postId") Long postId, @Param("now") LocalDateTime now);
}
