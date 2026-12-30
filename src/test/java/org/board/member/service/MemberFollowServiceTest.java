package org.board.member.service;

import jakarta.persistence.EntityManager;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.dto.FollowedMemberResponse;
import org.board.member.repository.MemberFollowRepository;
import org.board.member.repository.MemberRepository;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 팔로우·취소·내 팔로우 목록과 차단과의 관계(docs/60). 회원은 모두 이메일 미인증이다(미인증도 팔로우할 수 있다). */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({MemberFollowService.class, MemberBlockService.class, JpaAuditingConfig.class})
class MemberFollowServiceTest {

    static final String EMAIL = "me@test.com";
    static final String TARGET = "target@test.com";

    @Autowired
    MemberFollowService memberFollowService;
    @Autowired
    MemberBlockService memberBlockService;
    @Autowired
    MemberFollowRepository memberFollowRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    EntityManager entityManager;
    @Autowired
    JdbcTemplate jdbcTemplate;

    Member me;
    Member target;

    @BeforeEach
    void setUp() {
        me = memberRepository.save(new Member(EMAIL, "encoded", "나"));
        target = memberRepository.save(new Member(TARGET, "encoded", "대상"));
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    private boolean follows(Member follower, Member followed) {
        return memberFollowRepository.existsByFollowerIdAndFollowedId(follower.getId(), followed.getId());
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void 팔로우와_취소는_멱등이고_한쪽_방향이다() {
        memberFollowService.follow(EMAIL, target.getId());
        memberFollowService.follow(EMAIL, target.getId());
        assertThat(memberFollowRepository.countByFollowerId(me.getId())).isEqualTo(1);
        assertThat(follows(me, target)).isTrue();
        assertThat(follows(target, me)).isFalse();

        memberFollowService.unfollow(EMAIL, target.getId());
        memberFollowService.unfollow(EMAIL, target.getId());
        assertThat(memberFollowRepository.countByFollowerId(me.getId())).isZero();
    }

    @Test
    void 자기_자신은_400이고_없는_회원과_탈퇴한_회원은_404다() {
        assertThat(errorOf(() -> memberFollowService.follow(EMAIL, me.getId()))).isEqualTo(ErrorCode.CANNOT_FOLLOW_SELF);
        assertThat(errorOf(() -> memberFollowService.follow(EMAIL, 999_999L))).isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
        assertThat(errorOf(() -> memberFollowService.unfollow(EMAIL, 999_999L))).isEqualTo(ErrorCode.MEMBER_NOT_FOUND);

        target.withdraw("unusable");
        entityManager.flush();
        assertThat(errorOf(() -> memberFollowService.follow(EMAIL, target.getId())))
                .isEqualTo(ErrorCode.MEMBER_WITHDRAWN);
        assertThat(errorOf(() -> memberFollowService.unfollow(EMAIL, target.getId())))
                .isEqualTo(ErrorCode.MEMBER_WITHDRAWN);
    }

    @Test
    void 없는_회원이_요청하면_401이다() {
        assertThat(errorOf(() -> memberFollowService.follow("nobody@test.com", target.getId())))
                .isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(errorOf(() -> memberFollowService.findMine("nobody@test.com", 0, 10)))
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 정지된_회원도_팔로우할_수_있다() {
        me.suspend(Instant.now().plusSeconds(3600), "사유", target.getId());

        memberFollowService.follow(EMAIL, target.getId());

        assertThat(follows(me, target)).isTrue();
    }

    @Test
    void 천_명까지_팔로우하고_넘으면_409이며_이미_팔로우한_회원은_한도와_무관하게_된다() {
        // followed_id에는 FK가 없어(V38) 회원을 만들지 않고 행만 채운다
        List<Object[]> rows = new ArrayList<>();
        for (long i = 1; i < MemberFollowService.MAX_FOLLOWS; i++) {
            rows.add(new Object[]{me.getId(), 1_000_000L + i});
        }
        jdbcTemplate.batchUpdate("insert into member_follow (created_at, updated_at, follower_id, followed_id) "
                + "values (current_timestamp, current_timestamp, ?, ?)", rows);

        memberFollowService.follow(EMAIL, target.getId()); // 1,000번째
        Member another = memberRepository.save(new Member("another@test.com", "encoded", "또"));
        assertThat(errorOf(() -> memberFollowService.follow(EMAIL, another.getId())))
                .isEqualTo(ErrorCode.FOLLOW_LIMIT_EXCEEDED);
        memberFollowService.follow(EMAIL, target.getId());
        assertThat(memberFollowRepository.countByFollowerId(me.getId())).isEqualTo(MemberFollowService.MAX_FOLLOWS);
    }

    @Test
    void 차단한_회원은_팔로우할_수_없고_차단하면_내_팔로우만_지워지며_해제해도_되살아나지_않는다() {
        Member other = memberRepository.save(new Member("other@test.com", "encoded", "남"));
        memberFollowService.follow(EMAIL, target.getId());
        memberFollowService.follow(EMAIL, other.getId());
        memberFollowService.follow(TARGET, me.getId());

        memberBlockService.block(EMAIL, target.getId());

        assertThat(follows(me, target)).isFalse();
        assertThat(follows(me, other)).isTrue();
        assertThat(follows(target, me)).isTrue(); // 지우면 상대가 차단당한 사실을 안다
        assertThat(errorOf(() -> memberFollowService.follow(EMAIL, target.getId())))
                .isEqualTo(ErrorCode.CANNOT_FOLLOW_BLOCKED);

        memberBlockService.unblock(EMAIL, target.getId());
        assertThat(follows(me, target)).isFalse();
        memberFollowService.follow(EMAIL, target.getId());
        assertThat(follows(me, target)).isTrue();
    }

    @Test
    void 나를_차단한_회원도_팔로우할_수_있다() {
        memberBlockService.block(TARGET, me.getId());

        memberFollowService.follow(EMAIL, target.getId());

        assertThat(follows(me, target)).isTrue();
    }

    @Test
    void 내_팔로우_목록은_최근_팔로우_순이고_탈퇴한_회원은_빠지며_쿼리_수가_일정하다() {
        Member second = memberRepository.save(new Member("second@test.com", "encoded", "두번째"));
        Member gone = memberRepository.save(new Member("gone@test.com", "encoded", "떠남"));
        second.changeProfileImage("12345678-image", "image/png");
        memberFollowService.follow(EMAIL, target.getId());
        memberFollowService.follow(EMAIL, second.getId());
        memberFollowService.follow(EMAIL, gone.getId());
        memberFollowService.follow(TARGET, second.getId()); // 남의 팔로우는 섞이지 않는다
        gone.withdraw("unusable"); // 팔로우와 탈퇴가 겹쳐 남은 행
        flushAndClear();

        List<FollowedMemberResponse> following = memberFollowService.findMine(EMAIL, 0, 10).content();
        assertThat(following).extracting(FollowedMemberResponse::nickname).containsExactly("두번째", "대상");
        assertThat(following).extracting(FollowedMemberResponse::memberId)
                .containsExactly(second.getId(), target.getId());
        assertThat(following.get(0).profileImageUrl()).contains("/api/members/" + second.getId());
        assertThat(following.get(1).profileImageUrl()).isNull();
        assertThat(following).allSatisfy(f -> assertThat(f.followedAt()).isNotNull());

        long few = listQueryCount();
        for (int i = 0; i < 15; i++) {
            Member member = memberRepository.save(new Member("m" + i + "@test.com", "encoded", "회원" + i));
            memberFollowService.follow(EMAIL, member.getId());
        }
        assertThat(memberFollowService.findMine(EMAIL, 0, 10).totalElements()).isEqualTo(17);
        assertThat(listQueryCount()).isEqualTo(few);
    }

    /** size=1이라 팔로우가 적을 때도 전체 수 쿼리가 나간다. 많을 때는 size=10으로 읽어도 같아야 한다. */
    private long listQueryCount() {
        int size = memberFollowRepository.countByFollowerId(me.getId()) > 10 ? 10 : 1;
        flushAndClear();
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        memberFollowService.findMine(EMAIL, 0, size);
        return statistics.getPrepareStatementCount();
    }
}
