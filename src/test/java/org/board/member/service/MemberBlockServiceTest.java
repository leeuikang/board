package org.board.member.service;

import jakarta.persistence.EntityManager;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.dto.BlockedMemberResponse;
import org.board.member.repository.MemberBlockRepository;
import org.board.member.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 회원 차단·해제·내 차단 목록(docs/30). */
@DataJpaTest
@Import({MemberBlockService.class, JpaAuditingConfig.class})
class MemberBlockServiceTest {

    static final String EMAIL = "me@test.com";

    @Autowired
    MemberBlockService memberBlockService;
    @Autowired
    MemberBlockRepository memberBlockRepository;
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
        target = memberRepository.save(new Member("target@test.com", "encoded", "대상"));
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    private long blockRows() {
        return memberBlockRepository.countByBlockerId(me.getId());
    }

    @Test
    void 차단은_멱등이고_해제도_멱등이다() {
        memberBlockService.block(EMAIL, target.getId());
        memberBlockService.block(EMAIL, target.getId());
        assertThat(blockRows()).isEqualTo(1);
        assertThat(memberBlockRepository.existsByBlockerIdAndBlockedId(me.getId(), target.getId())).isTrue();

        memberBlockService.unblock(EMAIL, target.getId());
        memberBlockService.unblock(EMAIL, target.getId());
        assertThat(blockRows()).isZero();
    }

    @Test
    void 한쪽_방향이다() {
        memberBlockService.block(EMAIL, target.getId());

        assertThat(memberBlockRepository.existsByBlockerIdAndBlockedId(target.getId(), me.getId())).isFalse();
    }

    @Test
    void 자기_자신은_400이고_없는_회원과_탈퇴한_회원은_404다() {
        assertThat(errorOf(() -> memberBlockService.block(EMAIL, me.getId()))).isEqualTo(ErrorCode.CANNOT_BLOCK_SELF);
        assertThat(errorOf(() -> memberBlockService.block(EMAIL, 999_999L))).isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
        assertThat(errorOf(() -> memberBlockService.unblock(EMAIL, 999_999L))).isEqualTo(ErrorCode.MEMBER_NOT_FOUND);

        target.withdraw("unusable");
        entityManager.flush();
        assertThat(errorOf(() -> memberBlockService.block(EMAIL, target.getId()))).isEqualTo(ErrorCode.MEMBER_WITHDRAWN);
        assertThat(errorOf(() -> memberBlockService.unblock(EMAIL, target.getId())))
                .isEqualTo(ErrorCode.MEMBER_WITHDRAWN);
        assertThat(blockRows()).isZero();
    }

    @Test
    void 없는_회원이_요청하면_401이다() {
        assertThat(errorOf(() -> memberBlockService.block("nobody@test.com", target.getId())))
                .isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(errorOf(() -> memberBlockService.findMine("nobody@test.com", 0, 10)))
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 천_명까지_차단하고_넘으면_409이며_이미_차단한_회원은_한도와_무관하게_204다() {
        // blocked_id에는 FK가 없어(V19) 회원을 만들지 않고 차단 행만 채운다
        List<Object[]> rows = new ArrayList<>();
        for (long i = 1; i < MemberBlockService.MAX_BLOCKS; i++) {
            rows.add(new Object[]{me.getId(), 1_000_000L + i});
        }
        jdbcTemplate.batchUpdate("insert into member_block (created_at, updated_at, blocker_id, blocked_id) "
                + "values (current_timestamp, current_timestamp, ?, ?)", rows);

        memberBlockService.block(EMAIL, target.getId()); // 1,000번째
        assertThat(blockRows()).isEqualTo(MemberBlockService.MAX_BLOCKS);

        Member another = memberRepository.save(new Member("another@test.com", "encoded", "또"));
        assertThat(errorOf(() -> memberBlockService.block(EMAIL, another.getId())))
                .isEqualTo(ErrorCode.BLOCK_LIMIT_EXCEEDED);
        memberBlockService.block(EMAIL, target.getId());
        assertThat(blockRows()).isEqualTo(MemberBlockService.MAX_BLOCKS);
    }

    @Test
    void 내_차단_목록은_최근_차단_순으로_닉네임과_차단_시각을_담는다() {
        Member second = memberRepository.save(new Member("second@test.com", "encoded", "두번째"));
        memberRepository.save(new Member("third@test.com", "encoded", "안차단"));
        memberBlockService.block(EMAIL, target.getId());
        memberBlockService.block(EMAIL, second.getId());
        memberBlockService.block("target@test.com", second.getId()); // 남의 차단은 섞이지 않는다
        entityManager.flush();
        entityManager.clear();

        List<BlockedMemberResponse> blocks = memberBlockService.findMine(EMAIL, 0, 10).content();

        assertThat(blocks).extracting(BlockedMemberResponse::memberId).containsExactly(second.getId(), target.getId());
        assertThat(blocks).extracting(BlockedMemberResponse::nickname).containsExactly("두번째", "대상");
        assertThat(blocks).allSatisfy(b -> assertThat(b.blockedAt()).isNotNull());
        assertThat(memberBlockService.findMine(EMAIL, 1, 1).content()).extracting(BlockedMemberResponse::memberId)
                .containsExactly(target.getId());
    }
}
