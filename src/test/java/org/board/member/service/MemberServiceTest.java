package org.board.member.service;

import org.board.attachment.storage.ImageFiles;
import org.board.attachment.storage.LocalAttachmentStorage;
import org.board.audit.service.AdminAuditLogService;
import org.board.board.domain.Board;
import org.board.board.repository.BoardRepository;
import jakarta.persistence.EntityManager;
import org.board.comment.domain.Comment;
import org.board.comment.repository.CommentRepository;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.Role;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.MemberSignUpRequest;
import org.board.member.dto.MemberUpdateRequest;
import org.board.member.dto.MemberWithdrawRequest;
import org.board.member.dto.PasswordChangeRequest;
import org.board.member.dto.RoleChangeRequest;
import org.board.member.repository.MemberRepository;
import org.board.notification.domain.Notification;
import org.board.notification.domain.NotificationSetting;
import org.board.notification.domain.NotificationType;
import org.board.notification.repository.NotificationRepository;
import org.board.notification.repository.NotificationSettingRepository;
import org.board.post.domain.Post;
import org.board.post.domain.Bookmark;
import org.board.post.domain.PostLike;
import org.board.post.repository.BookmarkRepository;
import org.board.post.repository.PostLikeRepository;
import org.board.post.repository.PostRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@DataJpaTest
@Import({AdminAuditLogService.class, MemberService.class, ImageFiles.class, LocalAttachmentStorage.class, SecurityEventLogger.class, JpaAuditingConfig.class, MemberServiceTest.EncoderConfig.class,
        EmailVerificationService.class, EmailVerificationRateLimiter.class,
        EmailChangeService.class, EmailChangeRateLimiter.class})
class MemberServiceTest {

    @Autowired
    BoardRepository boardRepository;

    private Board free() {
        return boardRepository.findByCode("FREE").orElseThrow();
    }

    @TestConfiguration
    static class EncoderConfig {
        @Bean
        BCryptPasswordEncoder passwordEncoder() {
            return new BCryptPasswordEncoder();
        }
    }

    @Autowired
    MemberService memberService;

    /** 실패 횟수는 테스트 사이에 공유되므로 목으로 둔다. 실제 차단은 AuthHardeningIntegrationTest에서 확인한다. */
    @MockitoBean
    LoginAttemptService loginAttemptService;

    @Autowired
    MemberRepository memberRepository;

    @Autowired
    PostRepository postRepository;

    @Autowired
    CommentRepository commentRepository;

    @Autowired
    PostLikeRepository postLikeRepository;

    @Autowired
    BookmarkRepository bookmarkRepository;

    @Autowired
    NotificationRepository notificationRepository;

    @Autowired
    NotificationSettingRepository notificationSettingRepository;

    @Autowired
    EntityManager entityManager;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @Test
    void 가입하면_비밀번호는_BCrypt로_암호화되어_저장된다() {
        MemberResponse created = memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "닉네임"));

        assertThat(created.id()).isNotNull();
        assertThat(created.email()).isEqualTo("a@test.com");
        assertThat(created.nickname()).isEqualTo("닉네임");
        String stored = memberRepository.findByEmail("a@test.com").orElseThrow().getPassword();
        assertThat(stored).isNotEqualTo("password1").startsWith("$2");
        assertThat(new BCryptPasswordEncoder().matches("password1", stored)).isTrue();
    }

    @Test
    void 이미_가입된_이메일이면_DUPLICATE_EMAIL_예외가_난다() {
        memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "닉네임"));

        assertThatThrownBy(() -> memberService.signUp(new MemberSignUpRequest("a@test.com", "password2", "다른")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.DUPLICATE_EMAIL);
    }

    @Test
    void 비밀번호가_72바이트를_넘으면_PASSWORD_TOO_LONG_예외가_난다() {
        String koreanPassword = "가".repeat(25); // 25자지만 UTF-8로 75바이트

        assertThatThrownBy(() -> memberService.signUp(new MemberSignUpRequest("a@test.com", koreanPassword, "닉네임")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.PASSWORD_TOO_LONG);
    }

    @Test
    void 이메일로_내_정보를_조회한다() {
        memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "닉네임"));

        assertThat(memberService.findByEmail("a@test.com").nickname()).isEqualTo("닉네임");
    }

    @Test
    void 없는_회원이면_UNAUTHORIZED_예외가_난다() {
        assertThatThrownBy(() -> memberService.findByEmail("none@test.com"))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 닉네임을_수정한다() {
        memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "닉네임"));

        MemberResponse updated = memberService.updateMe("a@test.com", new MemberUpdateRequest("새닉", null));

        assertThat(updated.nickname()).isEqualTo("새닉");
        assertThat(memberRepository.findByEmail("a@test.com").orElseThrow().getNickname()).isEqualTo("새닉");
    }

    @Test
    void 비밀번호를_바꾸면_새_비밀번호로만_일치한다() {
        memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "닉네임"));

        memberService.changePassword("a@test.com", new PasswordChangeRequest("password1", "newpassword2"));

        String stored = memberRepository.findByEmail("a@test.com").orElseThrow().getPassword();
        assertThat(new BCryptPasswordEncoder().matches("newpassword2", stored)).isTrue();
        assertThat(new BCryptPasswordEncoder().matches("password1", stored)).isFalse();
    }

    @Test
    void 현재_비밀번호가_틀리면_WRONG_PASSWORD_이고_비밀번호는_그대로다() {
        memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "닉네임"));
        String before = memberRepository.findByEmail("a@test.com").orElseThrow().getPassword();

        assertThatThrownBy(() -> memberService.changePassword(
                "a@test.com", new PasswordChangeRequest("wrong-password", "newpassword2")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.WRONG_PASSWORD);
        assertThat(memberRepository.findByEmail("a@test.com").orElseThrow().getPassword()).isEqualTo(before);
        verify(loginAttemptService).recordFailure("a@test.com");
    }

    @Test
    void 현재_비밀번호를_너무_많이_틀려_막혔으면_맞아도_PASSWORD_ATTEMPTS_EXCEEDED_이고_바뀌지_않는다() {
        memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "닉네임"));
        String before = memberRepository.findByEmail("a@test.com").orElseThrow().getPassword();
        given(loginAttemptService.isLocked("a@test.com")).willReturn(true);

        assertThatThrownBy(() -> memberService.changePassword(
                "a@test.com", new PasswordChangeRequest("password1", "newpassword2")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.PASSWORD_ATTEMPTS_EXCEEDED);
        assertThatThrownBy(() -> memberService.withdraw("a@test.com", new MemberWithdrawRequest("password1")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.PASSWORD_ATTEMPTS_EXCEEDED);
        Member stored = memberRepository.findByEmail("a@test.com").orElseThrow();
        assertThat(stored.getPassword()).isEqualTo(before);
        assertThat(stored.isWithdrawn()).isFalse();
    }

    @Test
    void 현재_비밀번호가_맞으면_실패_횟수를_초기화한다() {
        memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "닉네임"));

        memberService.changePassword("a@test.com", new PasswordChangeRequest("password1", "newpassword2"));

        verify(loginAttemptService).reset("a@test.com");
        verify(loginAttemptService, never()).recordFailure("a@test.com");
    }

    @Test
    void 현재_비밀번호가_72바이트를_넘어도_500이_아니라_WRONG_PASSWORD_이다() {
        memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "닉네임"));

        assertThatThrownBy(() -> memberService.changePassword(
                "a@test.com", new PasswordChangeRequest("가".repeat(50), "newpassword2")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.WRONG_PASSWORD);
        assertThatThrownBy(() -> memberService.withdraw("a@test.com", new MemberWithdrawRequest("가".repeat(50))))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.WRONG_PASSWORD);
    }

    @Test
    void 새_비밀번호가_72바이트를_넘으면_NEW_PASSWORD_TOO_LONG_이다() {
        memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "닉네임"));

        assertThatThrownBy(() -> memberService.changePassword(
                "a@test.com", new PasswordChangeRequest("password1", "가".repeat(25))))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.NEW_PASSWORD_TOO_LONG);
    }

    @Test
    void 탈퇴하면_글_댓글은_남고_작성자가_탈퇴한_회원이_되며_본인_좋아요만_지워진다() {
        Member leaver = memberRepository.save(new Member("leaver@test.com", encoder.encode("password1"), "떠날사람"));
        Member other = memberRepository.save(new Member("other@test.com", encoder.encode("password1"), "남은사람"));
        Post leaversPost = postRepository.save(new Post("내 글", "본문", leaver, free()));
        Post othersPost = postRepository.save(new Post("남의 글", "본문", other, free()));
        Comment othersCommentOnMine = commentRepository.save(new Comment(leaversPost, "남의 댓글", other));
        Comment leaversComment = commentRepository.save(new Comment(othersPost, "내 댓글", leaver));
        postLikeRepository.save(new PostLike(othersPost, leaver));
        postLikeRepository.save(new PostLike(leaversPost, leaver));
        postLikeRepository.save(new PostLike(leaversPost, other));
        entityManager.flush();
        entityManager.clear();

        memberService.withdraw("leaver@test.com", new MemberWithdrawRequest("password1"));
        entityManager.flush();
        entityManager.clear();

        assertThat(postRepository.findById(leaversPost.getId())).isPresent();
        assertThat(commentRepository.findById(othersCommentOnMine.getId())).isPresent(); // 남의 댓글은 그대로
        Comment kept = commentRepository.findById(leaversComment.getId()).orElseThrow();
        assertThat(kept.getMember().getNickname()).isEqualTo("탈퇴한 회원");
        assertThat(postRepository.findById(leaversPost.getId()).orElseThrow().getMember().getNickname())
                .isEqualTo("탈퇴한 회원");
        assertThat(postLikeRepository.findAll()).extracting(l -> l.getMember().getEmail())
                .containsExactly("other@test.com"); // 본인 좋아요 둘은 지워지고 남의 좋아요는 그대로
        assertThat(memberRepository.findByEmail("leaver@test.com")).isEmpty();
        assertThat(memberRepository.findById(leaver.getId()).orElseThrow().isWithdrawn()).isTrue();
    }

    @Test
    void 탈퇴하면_본인_스크랩만_지워진다() {
        Member leaver = memberRepository.save(new Member("leaver@test.com", encoder.encode("password1"), "떠날사람"));
        Member other = memberRepository.save(new Member("other@test.com", encoder.encode("password1"), "남은사람"));
        Post othersPost = postRepository.save(new Post("남의 글", "본문", other, free()));
        Post leaversPost = postRepository.save(new Post("내 글", "본문", leaver, free()));
        bookmarkRepository.save(new Bookmark(othersPost, leaver));
        bookmarkRepository.save(new Bookmark(leaversPost, leaver));
        bookmarkRepository.save(new Bookmark(leaversPost, other));
        entityManager.flush();
        entityManager.clear();

        memberService.withdraw("leaver@test.com", new MemberWithdrawRequest("password1"));
        entityManager.flush();
        entityManager.clear();

        assertThat(bookmarkRepository.findAll()).extracting(b -> b.getMember().getEmail())
                .containsExactly("other@test.com"); // 본인 스크랩 둘은 지워지고 남의 스크랩은 그대로
    }

    @Test
    void 탈퇴하면_받은_알림만_지워지고_내가_행동해_남이_받은_알림은_남는다() {
        Member leaver = memberRepository.save(new Member("leaver@test.com", encoder.encode("password1"), "떠날사람"));
        Member other = memberRepository.save(new Member("other@test.com", encoder.encode("password1"), "남은사람"));
        Post leaversPost = postRepository.save(new Post("내 글", "본문", leaver, free()));
        Post othersPost = postRepository.save(new Post("남의 글", "본문", other, free()));
        Comment received = commentRepository.save(new Comment(leaversPost, "댓글", other));
        Comment sent = commentRepository.save(new Comment(othersPost, "댓글", leaver));
        notificationRepository.save(new Notification(leaver, NotificationType.COMMENT, received));
        notificationRepository.save(new Notification(other, NotificationType.COMMENT, sent));
        entityManager.flush();
        entityManager.clear();

        memberService.withdraw("leaver@test.com", new MemberWithdrawRequest("password1"));
        entityManager.flush();
        entityManager.clear();

        assertThat(notificationRepository.count()).isEqualTo(1);
        assertThat(notificationRepository.countByRecipientIdAndReadAtIsNull(other.getId())).isEqualTo(1);
    }

    @Test
    void 탈퇴하면_본인의_알림_설정만_지워진다() {
        Member leaver = memberRepository.save(new Member("leaver@test.com", encoder.encode("password1"), "떠날사람"));
        Member other = memberRepository.save(new Member("other@test.com", encoder.encode("password1"), "남은사람"));
        notificationSettingRepository.save(new NotificationSetting(leaver, NotificationType.COMMENT));
        notificationSettingRepository.save(new NotificationSetting(leaver, NotificationType.MENTION));
        notificationSettingRepository.save(new NotificationSetting(other, NotificationType.MENTION));
        entityManager.flush();
        entityManager.clear();

        memberService.withdraw("leaver@test.com", new MemberWithdrawRequest("password1"));
        entityManager.flush();
        entityManager.clear();

        assertThat(notificationSettingRepository.findTypesByMemberId(leaver.getId())).isEmpty();
        assertThat(notificationSettingRepository.findTypesByMemberId(other.getId()))
                .containsExactly(NotificationType.MENTION);
    }

    @Test
    void 탈퇴한_회원은_옛_비밀번호로_일치하지_않고_같은_이메일로_다시_가입할_수_있다() {
        memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "닉네임"));
        Long id = memberRepository.findByEmail("a@test.com").orElseThrow().getId();

        memberService.withdraw("a@test.com", new MemberWithdrawRequest("password1"));
        entityManager.flush();
        entityManager.clear();

        assertThat(encoder.matches("password1", memberRepository.findById(id).orElseThrow().getPassword())).isFalse();
        assertThat(memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "새닉")).id())
                .isNotEqualTo(id);
    }

    @Test
    void 탈퇴할_때_비밀번호가_틀리면_아무것도_바뀌지_않는다() {
        Member member = memberRepository.save(new Member("a@test.com", encoder.encode("password1"), "닉네임"));
        Post post = postRepository.save(new Post("글", "본문", member, free()));
        postLikeRepository.save(new PostLike(post, member));
        entityManager.flush();
        entityManager.clear();

        assertThatThrownBy(() -> memberService.withdraw("a@test.com", new MemberWithdrawRequest("wrong-password")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.WRONG_PASSWORD);

        assertThat(memberRepository.findByEmail("a@test.com").orElseThrow().getNickname()).isEqualTo("닉네임");
        assertThat(postLikeRepository.findAll()).hasSize(1);
    }

    @Test
    void 가입한_회원은_USER다() {
        memberService.signUp(new MemberSignUpRequest("a@test.com", "password1", "닉네임"));

        assertThat(memberRepository.findByEmail("a@test.com").orElseThrow().getRole()).isEqualTo(Role.USER);
    }

    @Test
    void 관리자는_회원을_승격할_수_있다() {
        saveAdmin("admin@test.com");
        memberRepository.save(new Member("user@test.com", "encoded", "회원"));

        memberService.changeRole("admin@test.com", new RoleChangeRequest("USER@test.com", Role.ADMIN)); // 이메일 대소문자 무시
        assertThat(memberRepository.findByEmail("user@test.com").orElseThrow().getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    void 관리자는_다른_관리자도_자기_자신도_강등할_수_없다() {
        saveAdmin("admin@test.com");
        saveAdmin("admin2@test.com");

        assertThatThrownBy(() -> memberService.changeRole("admin@test.com", new RoleChangeRequest("admin2@test.com", Role.USER)))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.CANNOT_DEMOTE_ADMIN);
        assertThatThrownBy(() -> memberService.changeRole("admin@test.com", new RoleChangeRequest("Admin@test.com", Role.USER)))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.CANNOT_DEMOTE_ADMIN);
        assertThat(memberRepository.findByEmail("admin@test.com").orElseThrow().isAdmin()).isTrue();
        assertThat(memberRepository.findByEmail("admin2@test.com").orElseThrow().isAdmin()).isTrue();
    }

    @Test
    void 관리자가_아니면_역할을_바꿀_수_없다() {
        memberRepository.save(new Member("user@test.com", "encoded", "회원"));
        memberRepository.save(new Member("other@test.com", "encoded", "다른"));

        assertThatThrownBy(() -> memberService.changeRole("user@test.com", new RoleChangeRequest("user@test.com", Role.ADMIN)))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> memberService.changeRole("user@test.com", new RoleChangeRequest("other@test.com", Role.ADMIN)))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(memberRepository.findByEmail("user@test.com").orElseThrow().getRole()).isEqualTo(Role.USER);
    }

    @Test
    void 없는_회원은_MEMBER_NOT_FOUND다() {
        saveAdmin("admin@test.com");

        assertThatThrownBy(() -> memberService.changeRole("admin@test.com", new RoleChangeRequest("none@test.com", Role.ADMIN)))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
    }

    @Test
    void 관리자는_탈퇴할_수_없다() {
        Member admin = new Member("admin@test.com", encoder.encode("password1"), "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);

        assertThatThrownBy(() -> memberService.withdraw("admin@test.com", new MemberWithdrawRequest("password1")))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.ADMIN_CANNOT_WITHDRAW);
        Member kept = memberRepository.findByEmail("admin@test.com").orElseThrow();
        assertThat(kept.isWithdrawn()).isFalse();
        assertThat(kept.isAdmin()).isTrue();
    }

    private void saveAdmin(String email) {
        Member admin = new Member(email, "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
    }
}
