package org.board.post.service;

import jakarta.persistence.EntityManager;
import org.board.attachment.service.AttachmentService;
import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.notification.service.MentionNotifier;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.dto.PageResponse;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.member.service.SecurityEventLogger;
import org.board.member.service.WriteRateLimiter;
import org.board.poll.service.PollService;
import org.board.post.domain.PostPeriod;
import org.board.post.domain.PostSort;
import org.board.post.dto.DraftRequest;
import org.board.post.dto.DraftResponse;
import org.board.post.dto.DraftSummaryResponse;
import org.board.post.dto.PostResponse;
import org.board.post.repository.PostDraftRepository;
import org.board.post.repository.PostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.board.member.MemberFixtures.verified;

/** 임시 저장(docs/35). 실패한 게시가 롤백되어 임시 글이 남는 것과 동시 저장은 DraftIntegrationTest가 본다. */
@DataJpaTest(properties = "board.write-limit.post=3") // 테스트 설정은 한도를 크게 둔다. 게시가 한도를 함께 세는지 보려고 실제 값
@Import({AdminAuditLogService.class, DraftService.class, PostService.class, AttachmentService.class, LocalAttachmentStorage.class, ImageFiles.class, PollService.class, ViewCountDeduplicator.class, SecurityEventLogger.class,
        WriteRateLimiter.class, MentionNotifier.class, JpaAuditingConfig.class, LocalValidatorFactoryBean.class})
class DraftServiceTest {

    static final String ME = "me@test.com";
    static final String OTHER = "other@test.com";

    @Autowired
    DraftService draftService;
    @Autowired
    PostService postService;
    @Autowired
    PostDraftRepository draftRepository;
    @Autowired
    PostRepository postRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    EntityManager entityManager;

    Member me;

    @BeforeEach
    void setUp() {
        me = memberRepository.save(verified(new Member(ME, "encoded", "나")));
        memberRepository.save(verified(new Member(OTHER, "encoded", "남")));
    }

    private DraftResponse draft(String email, String board, String title, String content) {
        return draftService.create(email, new DraftRequest(board, title, content));
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    private String messageOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getMessage();
    }

    @Test
    void 저장하고_보고_고치고_지울_수_있다() {
        DraftResponse created = draft(ME, "FREE", "제목", "본문");
        assertThat(created.id()).isNotNull();
        assertThat(created.createdAt()).isNotNull();

        assertThat(draftService.find(ME, created.id()))
                .extracting(DraftResponse::board, DraftResponse::title, DraftResponse::content)
                .containsExactly("FREE", "제목", "본문");

        DraftResponse updated = draftService.update(ME, created.id(), new DraftRequest(null, "새 제목", null));
        assertThat(updated).extracting(DraftResponse::board, DraftResponse::title, DraftResponse::content)
                .containsExactly(null, "새 제목", null);

        draftService.delete(ME, created.id());
        assertThat(draftRepository.count()).isZero();
    }

    @Test
    void 목록은_내_임시_글만_최근_저장순이다() {
        DraftResponse first = draft(ME, null, "먼저", null);
        draft(ME, null, "나중", null);
        draft(OTHER, null, "남의 글", null);
        entityManager.flush();
        // 시계 해상도와 무관하게 순서를 정하려고 시각을 직접 준다. 먼저 쓴 글을 나중에 고친 것처럼
        entityManager.createNativeQuery("update post_draft set updated_at = ? where id = ?")
                .setParameter(1, LocalDateTime.now().plusMinutes(1)).setParameter(2, first.id()).executeUpdate();
        entityManager.clear();

        PageResponse<DraftSummaryResponse> mine = draftService.findMine(ME, 0, 10);

        assertThat(mine.content()).extracting(DraftSummaryResponse::title).containsExactly("먼저", "나중");
    }

    @Test
    void 남의_임시_글은_보기_고치기_지우기_게시_모두_404다() {
        Long id = draft(OTHER, "FREE", "남의 글", "본문").id();

        assertThat(errorOf(() -> draftService.find(ME, id))).isEqualTo(ErrorCode.DRAFT_NOT_FOUND);
        assertThat(errorOf(() -> draftService.update(ME, id, new DraftRequest(null, "x", null))))
                .isEqualTo(ErrorCode.DRAFT_NOT_FOUND);
        assertThat(errorOf(() -> draftService.delete(ME, id))).isEqualTo(ErrorCode.DRAFT_NOT_FOUND);
        assertThat(errorOf(() -> draftService.publish(ME, id))).isEqualTo(ErrorCode.DRAFT_NOT_FOUND);
        assertThat(errorOf(() -> draftService.find(ME, 9999L))).isEqualTo(ErrorCode.DRAFT_NOT_FOUND);
        assertThat(draftService.find(OTHER, id).title()).isEqualTo("남의 글");
    }

    @Test
    void 제목과_본문이_모두_비면_400이고_하나만_있으면_저장된다() {
        assertThat(messageOf(() -> draft(ME, "FREE", null, " ")))
                .isEqualTo("title: 제목이나 본문 중 하나는 있어야 합니다.");
        Long id = draft(ME, null, null, "본문만").id();
        draft(ME, null, "제목만", null);

        assertThat(errorOf(() -> draftService.update(ME, id, new DraftRequest("FREE", "", null))))
                .isEqualTo(ErrorCode.EMPTY_DRAFT);
    }

    @Test
    void 스무_개까지_저장되고_넘으면_409이며_다른_회원과는_따로_센다() {
        for (int i = 0; i < DraftService.MAX_DRAFTS; i++) {
            draft(ME, null, "임시" + i, null);
        }

        assertThat(errorOf(() -> draft(ME, null, "하나 더", null))).isEqualTo(ErrorCode.DRAFT_LIMIT_EXCEEDED);
        draft(OTHER, null, "남은 따로", null);

        draftService.delete(ME, draftService.findMine(ME, 0, 1).content().get(0).id());
        draft(ME, null, "지운 뒤", null);
    }

    @Test
    void 게시하면_임시_글의_내용으로_글이_생기고_임시_글이_지워진다() {
        Long id = draft(ME, "QNA", "질문", "내용").id();

        PostResponse post = draftService.publish(ME, id);

        assertThat(post.title()).isEqualTo("질문");
        assertThat(post.content()).isEqualTo("내용");
        assertThat(post.board().code()).isEqualTo("QNA");
        assertThat(post.authorId()).isEqualTo(me.getId());
        assertThat(postRepository.findById(post.id())).isPresent();
        assertThat(draftRepository.findById(id)).isEmpty();
    }

    @Test
    void 게시는_글_작성과_같은_입력값_검증_메시지를_돌려준다() {
        Long noBoard = draft(ME, null, "제목", "본문").id();
        Long noTitle = draft(ME, "FREE", null, "본문").id();
        Long noContent = draft(ME, "FREE", "제목", " ").id();

        assertThat(messageOf(() -> draftService.publish(ME, noBoard))).isEqualTo("board: 게시판은 필수입니다.");
        assertThat(messageOf(() -> draftService.publish(ME, noTitle))).isEqualTo("title: 제목은 필수입니다.");
        assertThat(messageOf(() -> draftService.publish(ME, noContent))).isEqualTo("content: 본문은 필수입니다.");
        assertThat(errorOf(() -> draftService.publish(ME, noBoard))).isEqualTo(ErrorCode.INVALID_DRAFT);
    }

    @Test
    void 게시는_없는_게시판_400_공지_403을_글_작성과_같게_돌려준다() {
        Long unknown = draft(ME, "NOPE", "제목", "본문").id();
        Long notice = draft(ME, "NOTICE", "제목", "본문").id();

        assertThat(errorOf(() -> draftService.publish(ME, unknown))).isEqualTo(ErrorCode.INVALID_BOARD);
        assertThat(errorOf(() -> draftService.publish(ME, notice))).isEqualTo(ErrorCode.ADMIN_ONLY_BOARD);
    }

    @Test
    void 정지_회원은_저장할_수_있고_게시는_403이다() {
        Long id = draft(ME, "FREE", "제목", "본문").id();
        memberRepository.findByEmail(ME).orElseThrow().suspend(null, "테스트", null);

        draft(ME, "FREE", "정지 중에도 저장", null);

        assertThat(errorOf(() -> draftService.publish(ME, id))).isEqualTo(ErrorCode.MEMBER_SUSPENDED);
    }

    @Test
    void 미인증_회원은_저장할_수_있고_게시는_403이다() {
        memberRepository.save(new Member("new@test.com", "encoded", "새 회원"));
        Long id = draft("new@test.com", "FREE", "제목", "본문").id();

        assertThat(errorOf(() -> draftService.publish("new@test.com", id))).isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
    }

    @Test
    void 게시는_글_작성_속도_제한을_함께_센다() {
        Long id = draft(ME, "FREE", "제목", "본문").id();
        for (int i = 0; i < 3; i++) { // 기본 1분에 3개(docs/20)
            draftService.publish(ME, draft(ME, "FREE", "글" + i, "본문").id());
        }

        assertThat(errorOf(() -> draftService.publish(ME, id))).isEqualTo(ErrorCode.POST_RATE_LIMITED);
    }

    @Test
    void 임시_글은_글_목록_검색_회원_글_인기_글에_나오지_않는다() {
        draft(ME, "FREE", "임시 글", "본문");
        entityManager.flush();
        entityManager.clear();

        assertThat(postService.findAll(null, null, null, null, PostSort.LATEST, 0, 10).content()).isEmpty();
        assertThat(postService.findAll(null, "FREE", "임시", null, PostSort.LATEST, 0, 10).content()).isEmpty();
        assertThat(postService.findByMember(null, me.getId(), 0, 10).posts().content()).isEmpty();
        assertThat(postService.findMine(ME, 0, 10).content()).isEmpty();
        assertThat(postService.findPopular(null, null, PostPeriod.MONTH, 10)).isEmpty();
    }

    @Test
    void 탈퇴한_회원은_임시_글을_다룰_수_없다() {
        Long id = draft(ME, "FREE", "제목", "본문").id();
        Member member = memberRepository.findByEmail(ME).orElseThrow();
        member.withdraw("unusable");
        entityManager.flush();

        assertThat(errorOf(() -> draftService.update(ME, id, new DraftRequest(null, "x", null))))
                .isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(errorOf(() -> draftService.find(ME, id))).isEqualTo(ErrorCode.DRAFT_NOT_FOUND);
    }
}
