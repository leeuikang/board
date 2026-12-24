package org.board.member.service;

import jakarta.persistence.EntityManager;
import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.Role;
import org.board.member.dto.MemberSuspendRequest;
import org.board.member.dto.SuspendedMemberResponse;
import org.board.member.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** 정지 회원 목록(docs/26). */
@DataJpaTest
@Import({AdminAuditLogService.class, MemberService.class, ImageFiles.class, LocalAttachmentStorage.class, SecurityEventLogger.class, JpaAuditingConfig.class, MemberServiceTest.EncoderConfig.class,
        EmailVerificationService.class, EmailVerificationRateLimiter.class,
        EmailChangeService.class, EmailChangeRateLimiter.class})
class SuspendedMemberListTest {

    static final String ADMIN = "admin@test.com";

    @Autowired
    MemberService memberService;
    @MockitoBean
    LoginAttemptService loginAttemptService;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    EntityManager entityManager;

    Member admin;

    @BeforeEach
    void setUp() {
        admin = memberRepository.save(new Member(ADMIN, "encoded", "관리자"));
        admin.changeRole(Role.ADMIN);
    }

    private Member member(String email, String nickname) {
        return memberRepository.save(new Member(email, "encoded", nickname));
    }

    private void suspend(String email, Integer days) {
        memberService.suspend(ADMIN, new MemberSuspendRequest(email, days, "도배"));
    }

    private PageResponse<SuspendedMemberResponse> list(String q, int page, int size) {
        entityManager.flush();
        entityManager.clear();
        return memberService.findSuspended(ADMIN, q, page, size);
    }

    @Test
    void 끝_시각이_빠른_순이고_영구_정지는_맨_뒤_같으면_id_순이다() {
        member("perm1@test.com", "영구1");
        member("long@test.com", "긴정지");
        member("perm2@test.com", "영구2");
        member("short@test.com", "짧은정지");
        member("normal@test.com", "보통");
        suspend("perm1@test.com", null);
        suspend("long@test.com", 30);
        suspend("perm2@test.com", null);
        suspend("short@test.com", 1);

        PageResponse<SuspendedMemberResponse> page = list(null, 0, 10);

        assertThat(page.content()).extracting(SuspendedMemberResponse::email)
                .containsExactly("short@test.com", "long@test.com", "perm1@test.com", "perm2@test.com");
        assertThat(page.content().get(2).suspendedUntil()).isNull(); // 영구 정지
        assertThat(page.totalElements()).isEqualTo(4);
    }

    @Test
    void 항목에_정지_정보와_정지한_시각_관리자가_담긴다() {
        Member target = member("user@test.com", "회원");
        suspend("user@test.com", 7);

        SuspendedMemberResponse item = list(null, 0, 10).content().get(0);

        assertThat(item.id()).isEqualTo(target.getId());
        assertThat(item.email()).isEqualTo("user@test.com");
        assertThat(item.nickname()).isEqualTo("회원");
        assertThat(item.suspensionReason()).isEqualTo("도배");
        assertThat(item.suspendedUntil()).isCloseTo(Instant.now().plus(Duration.ofDays(7)), within(Duration.ofMinutes(1)));
        assertThat(item.suspendedAt()).isCloseTo(Instant.now(), within(Duration.ofMinutes(1)));
        assertThat(item.suspendedById()).isEqualTo(admin.getId());
    }

    @Test
    void 끝_시각이_지난_회원_해제된_회원_탈퇴한_회원은_나오지_않는다() {
        member("expired@test.com", "끝남").suspend(Instant.now().minusSeconds(1), "지난 정지", admin.getId());
        member("released@test.com", "해제");
        member("withdrawn@test.com", "탈퇴");
        member("active@test.com", "정지중");
        suspend("released@test.com", 7);
        memberService.unsuspend(ADMIN, "released@test.com");
        suspend("withdrawn@test.com", null);
        memberRepository.findByEmail("withdrawn@test.com").orElseThrow().withdraw("unusable");
        suspend("active@test.com", 7);

        assertThat(list(null, 0, 10).content()).extracting(SuspendedMemberResponse::email)
                .containsExactly("active@test.com");
    }

    @Test
    void 해제하거나_탈퇴하면_정지한_시각_관리자가_지워지고_다시_정지하면_새_값이_된다() {
        Member released = member("released@test.com", "해제");
        Member withdrawn = member("withdrawn@test.com", "탈퇴");
        suspend("released@test.com", 7);
        suspend("withdrawn@test.com", 7);

        memberService.unsuspend(ADMIN, "released@test.com");
        memberRepository.findByEmail("withdrawn@test.com").orElseThrow().withdraw("unusable");
        entityManager.flush();
        entityManager.clear();

        for (Long id : new Long[]{released.getId(), withdrawn.getId()}) {
            Member m = memberRepository.findById(id).orElseThrow();
            assertThat(m.getSuspendedAt()).isNull();
            assertThat(m.getSuspendedById()).isNull();
        }

        Member other = member("other-admin@test.com", "관리자2");
        other.changeRole(Role.ADMIN);
        suspend("released@test.com", 7);
        Instant first = memberRepository.findByEmail("released@test.com").orElseThrow().getSuspendedAt();
        memberService.suspend("other-admin@test.com", new MemberSuspendRequest("released@test.com", null, "다시"));

        SuspendedMemberResponse item = list(null, 0, 10).content().get(0);
        assertThat(item.suspendedById()).isEqualTo(other.getId());
        assertThat(item.suspendedAt()).isAfterOrEqualTo(first);
        assertThat(item.suspendedUntil()).isNull();
    }

    @Test
    void 페이지를_나눈다() {
        for (int i = 1; i <= 3; i++) {
            member("user" + i + "@test.com", "회원" + i);
            suspend("user" + i + "@test.com", i);
        }

        PageResponse<SuspendedMemberResponse> page1 = list(null, 1, 2);

        assertThat(page1.content()).extracting(SuspendedMemberResponse::email).containsExactly("user3@test.com");
        assertThat(page1.totalElements()).isEqualTo(3);
        assertThat(page1.totalPages()).isEqualTo(2);
    }

    @Test
    void q로_이메일이나_닉네임을_대소문자_무시하고_부분_일치로_찾는다() {
        member("spammer@test.com", "광고봇");
        member("troll@test.com", "SpamKing");
        member("other@test.com", "다른사람");
        suspend("spammer@test.com", 1);
        suspend("troll@test.com", 2);
        suspend("other@test.com", 3);

        assertThat(list("SPAM", 0, 10).content()).extracting(SuspendedMemberResponse::email)
                .containsExactly("spammer@test.com", "troll@test.com");
        assertThat(list("광고", 0, 10).content()).extracting(SuspendedMemberResponse::email)
                .containsExactly("spammer@test.com");
        assertThat(list("  ", 0, 10).totalElements()).isEqualTo(3); // 공백이면 전체
        assertThat(list(" troll ", 0, 10).content()).hasSize(1); // 앞뒤 공백은 지운다
    }

    @Test
    void q의_퍼센트_밑줄_느낌표는_글자_그대로_찾는다() {
        member("a_b@test.com", "100%회원");
        member("axb@test.com", "100점회원");
        member("bang@test.com", "와!%");
        suspend("a_b@test.com", 1);
        suspend("axb@test.com", 2);
        suspend("bang@test.com", 3);

        assertThat(list("!%", 0, 10).content()).extracting(SuspendedMemberResponse::email)
                .containsExactly("bang@test.com");

        assertThat(list("a_b", 0, 10).content()).extracting(SuspendedMemberResponse::email)
                .containsExactly("a_b@test.com");
        assertThat(list("100%", 0, 10).content()).extracting(SuspendedMemberResponse::email)
                .containsExactly("a_b@test.com");
    }

    @Test
    void 관리자가_아니면_403_없는_회원이면_401이다() {
        member("user@test.com", "회원");

        assertThatThrownBy(() -> memberService.findSuspended("user@test.com", null, 0, 10))
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> memberService.findSuspended("none@test.com", null, 0, 10))
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED);
    }
}
