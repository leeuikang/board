package org.board.post.repository;

import jakarta.persistence.LockModeType;
import org.board.post.domain.Post;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PostRepository extends JpaRepository<Post, Long> {

    /**
     * 목록에서 viewerEmail의 회원이 차단한 회원의 글을 뺀다(docs/30). 로그인하지 않아 viewerEmail이 null이면
     * {@code b.blocker.email = null}이 참이 되는 행이 없어 아무 글도 빠지지 않는다. 쿼리 수는 차단 수와 무관하다.
     */
    String NOT_BLOCKED_BY_VIEWER = """
            not exists (select 1 from MemberBlock b
                        where b.blocker.email = :viewerEmail and b.blocked.id = p.member.id)
            """;

    /**
     * tag가 붙은 글만 남긴다(docs/59). null이면 거르지 않는다. PostTag.normalize를 거친 값으로 준다.
     * PostgreSQL이 null 파라미터의 타입을 알 수 있게 cast한다.
     */
    String HAS_TAG = """
             and (cast(:tag as String) is null
                  or exists (select 1 from PostTag t where t.post.id = p.id and t.name = :tag))
            """;

    /**
     * 이 글들에 로그인한 내가 좋아요를 눌렀는지·스크랩했는지(docs/46·50). 글마다 한 줄이고, 두 값을 한 쿼리로 읽어 글 수와 무관하게
     * 한 번만 읽는다.
     */
    @Query("""
            select new org.board.post.repository.ViewerReaction(p.id,
                case when exists (select 1 from PostLike l where l.post.id = p.id and l.member.email = :email)
                     then true else false end,
                case when exists (select 1 from Bookmark b where b.post.id = p.id and b.member.email = :email)
                     then true else false end)
            from Post p where p.id in :postIds
            """)
    List<ViewerReaction> findViewerReactions(@Param("email") String email, @Param("postIds") Collection<Long> postIds);

    /** 한 게시판의 글(docs/23). 신고로 숨긴 글은 빠진다(docs/33). 관리자만 쓰는 게시판(공지)이면 서비스가 viewerEmail을 null로 넘겨 차단과 무관하게 보인다(docs/30). */
    @EntityGraph(attributePaths = {"member", "board"})
    @Query("select p from Post p where p.board.id = :boardId and p.hiddenAt is null and " + NOT_BLOCKED_BY_VIEWER
            + HAS_TAG)
    Page<Post> findByBoardId(@Param("boardId") Long boardId, @Param("viewerEmail") String viewerEmail,
                             @Param("tag") String tag, Pageable pageable);

    /** board 없이 조회한 전체 목록. 관리자만 쓰는 게시판(공지)의 글과 신고로 숨긴 글(docs/33)은 빠진다(docs/23). */
    @EntityGraph(attributePaths = {"member", "board"})
    @Query("select p from Post p where p.board.adminOnly = false and p.hiddenAt is null and " + NOT_BLOCKED_BY_VIEWER
            + HAS_TAG)
    Page<Post> findByBoardAdminOnlyFalse(@Param("viewerEmail") String viewerEmail, @Param("tag") String tag,
                                         Pageable pageable);

    /** 내 글은 게시판과 무관하게 모두. 신고로 숨긴 글도 나온다(docs/33). */
    @EntityGraph(attributePaths = {"member", "board"})
    Page<Post> findByMemberEmail(String email, Pageable pageable);

    /** 프로필의 글 수(docs/53). 로그인하지 않은 사람이 보는 회원 글 목록의 전체 수와 같다. */
    @Query("select count(p) from Post p where p.member.id = :memberId and p.hiddenAt is null")
    long countVisibleByMemberId(@Param("memberId") Long memberId);

    /**
     * 회원 글 목록(docs/27). 내 글처럼 게시판과 무관하게 모두(공지 포함). 차단한 회원이면 공지만 남는다(docs/30). 신고로 숨긴 글은 빠진다(docs/33).
     */
    @EntityGraph(attributePaths = {"member", "board"})
    @Query("select p from Post p where p.member.id = :memberId and p.hiddenAt is null and (p.board.adminOnly = true or "
            + NOT_BLOCKED_BY_VIEWER + ")")
    Page<Post> findByMemberId(@Param("memberId") Long memberId, @Param("viewerEmail") String viewerEmail,
                              Pageable pageable);

    /**
     * 팔로우한 회원의 글(docs/60). 회원 글 목록(27)처럼 공지도 나온다. 신고로 숨긴 글(33)은 빠진다. 차단하면 팔로우가 지워지므로
     * 차단 조건은 없다. 팔로우와 탈퇴가 겹쳐 남은 행으로 탈퇴한 회원의 글이 나오지 않게 한다.
     */
    @EntityGraph(attributePaths = {"member", "board"})
    @Query("""
            select p from Post p
            where p.hiddenAt is null and p.member.withdrawnAt is null
              and exists (select 1 from MemberFollow f
                          where f.follower.email = :followerEmail and f.followed.id = p.member.id)
            """)
    Page<Post> findByFollower(@Param("followerEmail") String followerEmail, Pageable pageable);

    /**
     * 인기 글(docs/34): since 뒤에 작성되고 좋아요가 있는 글. 전체 목록(23)처럼 공지 게시판의 글·숨긴 글(33)·차단한 회원의 글(30)은
     * 빠진다. 정렬·개수는 Pageable로 준다.
     */
    @EntityGraph(attributePaths = {"member", "board"})
    @Query("select p from Post p where p.createdAt >= :since and p.likeCount > 0 and p.board.adminOnly = false"
            + " and p.hiddenAt is null and " + NOT_BLOCKED_BY_VIEWER)
    List<Post> findPopular(@Param("since") LocalDateTime since, @Param("viewerEmail") String viewerEmail,
                           Pageable pageable);

    /**
     * 한 게시판의 인기 글(docs/47). 조건은 findPopular와 같고 게시판만 고른다. 관리자만 쓰는 게시판(공지)이면
     * 서비스가 viewerEmail을 null로 넘겨 차단과 무관하게 보인다(findByBoardId와 같음, docs/30).
     */
    @EntityGraph(attributePaths = {"member", "board"})
    @Query("select p from Post p where p.board.id = :boardId and p.createdAt >= :since and p.likeCount > 0"
            + " and p.hiddenAt is null and " + NOT_BLOCKED_BY_VIEWER)
    List<Post> findPopularInBoard(@Param("boardId") Long boardId, @Param("since") LocalDateTime since,
                                  @Param("viewerEmail") String viewerEmail, Pageable pageable);

    boolean existsByBoardId(Long boardId);

    /** 고정 공지(docs/24). 게시판과 무관하게 고정된 글. 신고로 숨긴 글은 빠진다(docs/33). 정렬·개수는 Pageable로 준다. */
    @EntityGraph(attributePaths = {"member", "board"})
    List<Post> findByPinnedAtIsNotNullAndHiddenAtIsNull(Pageable pageable);

    /**
     * 고정·해제(docs/24). 글을 잠근 뒤 부른다. 일괄 갱신이라 updatedAt(글 수정 시각)은 바뀌지 않는다.
     * 이미 고정됐거나(고정) 고정되지 않았으면(해제) 바뀌는 행이 없어 0이다.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Post p set p.pinnedAt = :now where p.id = :id and p.pinnedAt is null")
    int pin(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Post p set p.pinnedAt = null where p.id = :id and p.pinnedAt is not null")
    int unpin(@Param("id") Long id);

    /**
     * 신고 자동 숨김·해제(docs/33). 글을 잠근 뒤 부른다. 일괄 갱신이라 updatedAt(글 수정 시각)은 바뀌지 않는다.
     * 이미 숨겼거나(숨김) 숨기지 않았으면(해제) 바뀌는 행이 없어 0이다.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Post p set p.hiddenAt = :now where p.id = :id and p.hiddenAt is null")
    int hide(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Post p set p.hiddenAt = null where p.id = :id and p.hiddenAt is not null")
    int unhide(@Param("id") Long id);

    /**
     * 글 행을 잠그고 읽는다. 삭제·좋아요·댓글 작성처럼 글에 딸린 데이터를 바꾸는 요청을 글 단위로 줄 세워
     * 삭제와 동시에 들어온 댓글·좋아요가 남거나 같은 회원의 좋아요가 중복 저장되는 것을 막는다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Post p where p.id = :id")
    Optional<Post> findByIdForUpdate(@Param("id") Long id);

    /** 신고 승인(docs/41)에서 작성자 회원을 글보다 먼저 잠그려고, 글은 읽지 않고 작성자 id만 얻는다. */
    @Query("select p.member.id from Post p where p.id = :id")
    Optional<Long> findMemberIdById(@Param("id") Long id);

    /**
     * 조회수를 DB에서 한 번에 올린다(읽고-더하고-쓰지 않아 동시 조회도 빠지지 않는다). 일괄 갱신이라 updatedAt은 바뀌지 않는다.
     * 글 행에 쓰기 잠금을 걸어, 글을 잠근 삭제·수정이 끝날 때까지 기다린다. 갱신된 행이 0이면 글이 없는 것이다.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true) // 이어서 읽는 글이 갱신된 값이어야 한다
    @Query("update Post p set p.viewCount = p.viewCount + 1 where p.id = :id")
    int incrementViewCount(@Param("id") Long id);

    /**
     * 작성자(email)가 아니면 조회수를 올린다(docs/31). 0이면 글이 없거나 작성자 본인의 조회다.
     * 작성자 확인을 같은 갱신문에 넣어 회원을 따로 읽지 않는다. 잠금은 {@link #incrementViewCount}와 같다.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Post p set p.viewCount = p.viewCount + 1
            where p.id = :id and not exists (select 1 from Member m where m.id = p.member.id and m.email = :email)
            """)
    int incrementViewCountUnlessAuthor(@Param("id") Long id, @Param("email") String email);

    /** 좋아요·취소·탈퇴 때 글을 잠근 채로 부른다. 영속성 컨텍스트는 비우지 않는다(호출한 쪽이 이어서 쓴다). */
    @Modifying(flushAutomatically = true)
    @Query("update Post p set p.likeCount = p.likeCount + :delta where p.id = :id")
    void addLikeCount(@Param("id") Long id, @Param("delta") long delta);

    /**
     * 댓글·답글 작성·삭제 때 글을 잠근 채로 부른다. 영속성 컨텍스트는 비우지 않으므로, 이미 읽은 Post는 옛 댓글 수를 갖는다.
     * 같은 트랜잭션에서 그 Post를 고치면 옛 값으로 덮어쓰므로, 그럴 일이 생기면 먼저 다시 읽는다.
     */
    @Modifying(flushAutomatically = true)
    @Query("update Post p set p.commentCount = p.commentCount + :delta where p.id = :id")
    void addCommentCount(@Param("id") Long id, @Param("delta") long delta);

    /**
     * 제목 또는 본문에 keyword가 포함된 글. 대소문자 무시, 와일드카드는 '!'로 이스케이프해서 넘긴다.
     * 본문은 text 컬럼이다. H2에서 text는 CLOB이라 lower()에 바로 넣을 수 없어 문자열로 cast한다.
     * 한 게시판 안에서 찾는다(docs/23).
     */
    @EntityGraph(attributePaths = {"member", "board"})
    @Query("""
            select p from Post p
            where p.board.id = :boardId and p.hiddenAt is null
              and (lower(p.title) like lower(concat('%', :keyword, '%')) escape '!'
                   or lower(cast(p.content as String)) like lower(concat('%', :keyword, '%')) escape '!')
            """ + "and " + NOT_BLOCKED_BY_VIEWER + HAS_TAG)
    Page<Post> searchInBoard(@Param("boardId") Long boardId, @Param("keyword") String keyword,
                             @Param("viewerEmail") String viewerEmail, @Param("tag") String tag,
                             Pageable pageable);

    /** searchInBoard와 같은 조건으로 전체 목록에서 찾는다. 관리자만 쓰는 게시판(공지)의 글은 빠진다(docs/23). */
    @EntityGraph(attributePaths = {"member", "board"})
    @Query("""
            select p from Post p
            where p.board.adminOnly = false and p.hiddenAt is null
              and (lower(p.title) like lower(concat('%', :keyword, '%')) escape '!'
                   or lower(cast(p.content as String)) like lower(concat('%', :keyword, '%')) escape '!')
            """ + "and " + NOT_BLOCKED_BY_VIEWER + HAS_TAG)
    Page<Post> search(@Param("keyword") String keyword, @Param("viewerEmail") String viewerEmail,
                      @Param("tag") String tag, Pageable pageable);
}
