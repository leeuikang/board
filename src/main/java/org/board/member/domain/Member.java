package org.board.member.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import org.board.global.domain.BaseTimeEntity;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.global.exception.MemberSuspendedException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Locale;

@Entity
public class Member extends BaseTimeEntity {

    private static final String WITHDRAWN_EMAIL_PREFIX = "withdrawn-"; // '@'가 없어 가입 이메일과 겹치지 않는다
    private static final String WITHDRAWN_NICKNAME = "탈퇴한 회원";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String password;

    @Column(nullable = false, length = 20)
    private String nickname;

    /** 이 시각보다 먼저 만들어진 로그인 상태(세션·토큰)는 무효다. 가입·비밀번호 변경·이메일 변경(docs/32) 때 갱신한다. */
    @Column(nullable = false)
    private Instant credentialsChangedAt; // 세션·토큰 시각(Instant)과 시간대 변환 없이 비교한다

    private LocalDateTime withdrawnAt;

    /** 권한은 요청마다 이 값으로 확인한다. 바꾸면 로그인한 상태에서도 다음 요청부터 적용된다(docs/13). */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role = Role.USER;

    /** 관리자의 정지(docs/21). 쓰기만 막는다. 요청마다 이 값을 보므로 로그인한 상태에서도 다음 요청부터 적용된다. */
    @Column(nullable = false)
    private boolean suspended;

    /** 정지 끝 시각. 정지 중인데 null이면 영구 정지다. */
    private Instant suspendedUntil;

    @Column(length = 200)
    private String suspensionReason;

    /** 정지한(마지막으로 다시 정지한) 시각과 관리자 id(docs/26). 해제·탈퇴하면 지운다. 26 전에 정지된 회원은 null이다. */
    private Instant suspendedAt;

    /** FK 없음(V16): FK 확인이 관리자 회원 행을 잠가 잠금 순서가 늘지 않게 한다. 회원 행은 지워지지 않는다. */
    private Long suspendedById;

    /** 정지 중에 탈퇴했을 때만 원래 이메일의 해시를 남긴다. 정지가 끝날 때까지 같은 이메일로 다시 가입할 수 없다(docs/21). */
    @Column(length = 64)
    private String withdrawnEmailHash;

    /** 메일의 링크로 인증한 시각(docs/29). null이면 미인증이고 글·댓글 작성과 신고를 할 수 없다. 요청마다 이 값을 본다. */
    private Instant emailVerifiedAt;

    /** 자기소개(docs/53). 없으면 null. */
    @Column(length = 200)
    private String bio;

    /** 프로필 이미지의 디스크 파일 이름(UUID)과 올릴 때 확인한 형식(docs/53). 이미지가 없으면 둘 다 null. */
    @Column(length = 36)
    private String profileImageName;

    @Column(length = 20)
    private String profileImageType;

    /** 소셜로 가입해 아직 비밀번호를 정하지 않았으면 false(docs/56). 재설정 메일로 정하면 true가 된다. */
    @Column(nullable = false)
    private boolean passwordSet = true;

    protected Member() {
    }

    /** 이메일은 대소문자를 구분하지 않으므로 저장·비교 전에 이 형태로 맞춘다. */
    public static String normalizeEmail(String email) {
        return email.toLowerCase(Locale.ROOT);
    }

    /** 정규화한 이메일의 SHA-256(hex). 탈퇴한 정지 회원의 재가입을 막을 때 원문 대신 쓴다. */
    public static String emailHash(String normalizedEmail) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(normalizedEmail.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // 모든 JVM이 SHA-256을 지원해야 한다
        }
    }

    public Member(String email, String password, String nickname) {
        this.email = email;
        this.password = password;
        this.nickname = nickname;
        this.credentialsChangedAt = Instant.now();
    }

    /** 소셜로 가입한 회원(docs/56). 비밀번호는 아무도 모르는 값이다. */
    public static Member withoutPassword(String email, String unusableEncodedPassword, String nickname) {
        Member member = new Member(email, unusableEncodedPassword, nickname);
        member.passwordSet = false;
        return member;
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPassword() {
        return password;
    }

    public boolean isPasswordSet() {
        return passwordSet;
    }

    public String getNickname() {
        return nickname;
    }

    public Instant getCredentialsChangedAt() {
        return credentialsChangedAt;
    }

    public boolean isWithdrawn() {
        return withdrawnAt != null;
    }

    /** 글·댓글·알림 응답의 작성자·행동한 회원 id(docs/27). 탈퇴했으면 null: 탈퇴한 회원의 글을 id로 묶어 볼 수 없게 한다. */
    public Long getIdUnlessWithdrawn() {
        return isWithdrawn() ? null : id;
    }

    public Role getRole() {
        return role;
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    public void changeRole(Role role) {
        this.role = role;
    }

    /** 끝 시각이 지난 정지는 값이 남아 있어도 정지가 아니다. */
    public boolean isSuspended() {
        return suspended && (suspendedUntil == null || Instant.now().isBefore(suspendedUntil));
    }

    /** 저장된 값 그대로다(끝난 정지의 값일 수 있다). {@link #isSuspended()}가 참일 때만 의미가 있고, 그때 null이면 영구 정지다. */
    public Instant getSuspendedUntil() {
        return suspendedUntil;
    }

    public String getSuspensionReason() {
        return suspensionReason;
    }

    public Instant getSuspendedAt() {
        return suspendedAt;
    }

    public Long getSuspendedById() {
        return suspendedById;
    }

    /** until이 null이면 영구 정지. 이미 정지 중이면 끝 시각·사유·정지한 시각·관리자를 새 값으로 바꾼다. */
    public void suspend(Instant until, String reason, Long adminId) {
        this.suspended = true;
        this.suspendedUntil = until;
        this.suspensionReason = reason;
        this.suspendedAt = Instant.now();
        this.suspendedById = adminId;
    }

    public void unsuspend() {
        this.suspended = false;
        this.suspendedUntil = null;
        this.suspensionReason = null;
        this.suspendedAt = null;
        this.suspendedById = null;
    }

    /** 글·댓글 작성·수정, 신고, 프로필(닉네임·자기소개·이미지) 수정, 쪽지 보내기 전에 부른다(docs/21·53·55). 정지 중이면 403. */
    public void checkCanWrite() {
        if (isSuspended()) {
            throw new MemberSuspendedException(suspendedUntil);
        }
    }

    public boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }

    public void verifyEmail(Instant now) {
        this.emailVerifiedAt = now;
    }

    /**
     * 글·댓글·답글 작성, 신고, 파일 올리기(docs/42), 투표(docs/54), 쪽지 보내기(docs/55) 전에 정지 확인({@link #checkCanWrite()}) 다음에 부른다(docs/29). 미인증이면 403.
     * 관리자는 DB에서 직접 만들므로 확인하지 않는다.
     */
    public void checkEmailVerified() {
        if (!isAdmin() && !isEmailVerified()) {
            throw new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
    }

    public void updateNickname(String nickname) {
        this.nickname = nickname;
    }

    /** 비었으면 null로 둔다(docs/53). */
    public void updateBio(String bio) {
        this.bio = bio == null || bio.isBlank() ? null : bio.strip();
    }

    public String getBio() {
        return bio;
    }

    public void changeProfileImage(String storedName, String contentType) {
        this.profileImageName = storedName;
        this.profileImageType = contentType;
    }

    public void removeProfileImage() {
        this.profileImageName = null;
        this.profileImageType = null;
    }

    public String getProfileImageName() {
        return profileImageName;
    }

    public String getProfileImageType() {
        return profileImageType;
    }

    /** 이미지가 없으면 null(탈퇴하면 이미지도 지운다). v는 파일마다 달라, 이미지를 바꾸면 브라우저가 새로 받는다. */
    public String getProfileImageUrl() {
        return profileImageName == null ? null
                : "/api/members/" + id + "/profile-image?v=" + profileImageName.substring(0, 8);
    }

    public void changePassword(String encodedPassword) {
        this.password = encodedPassword;
        this.passwordSet = true;
        this.credentialsChangedAt = Instant.now();
    }

    /**
     * 메일 링크로 확인한 새 이메일로 바꾼다(docs/32). 새 이메일로 링크를 열었으므로 인증된 것으로 하고,
     * 세션 이름과 JWT의 sub가 이메일이라 이전 로그인은 어차피 회원을 찾지 못하지만 비밀번호 변경처럼 시각도 갱신한다.
     */
    public void changeEmail(String newEmail, Instant now) {
        this.email = newEmail;
        this.emailVerifiedAt = now;
        this.credentialsChangedAt = now;
    }

    /**
     * 탈퇴 처리. 글·댓글이 가리키는 행은 남기되, 이메일을 이메일 형식이 아닌 회원별 고유 값으로 바꿔
     * 같은 이메일로 다시 가입할 수 있게 하고, 로그인할 수 없는 비밀번호로 덮어쓴다.
     * 정지 중이면 원래 이메일의 해시와 정지 끝 시각을 남겨, 정지가 끝날 때까지 재가입을 막는다(docs/21).
     * 정지 사유와 정지한 시각·관리자(docs/26), 자기소개와 프로필 이미지(docs/53)는 익명화를 위해 지운다.
     */
    public void withdraw(String unusableEncodedPassword) {
        if (isSuspended()) {
            this.withdrawnEmailHash = emailHash(email);
        }
        this.suspensionReason = null;
        this.suspendedAt = null;
        this.suspendedById = null;
        this.bio = null;
        removeProfileImage();
        this.email = WITHDRAWN_EMAIL_PREFIX + id;
        this.password = unusableEncodedPassword;
        this.nickname = WITHDRAWN_NICKNAME;
        this.withdrawnAt = LocalDateTime.now();
    }
}
