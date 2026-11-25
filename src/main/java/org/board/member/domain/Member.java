package org.board.member.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import org.board.global.domain.BaseTimeEntity;

import java.time.Instant;
import java.time.LocalDateTime;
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

    /** 이 시각보다 먼저 만들어진 로그인 상태(세션·토큰)는 무효다. 가입·비밀번호 변경 때 갱신한다. */
    @Column(nullable = false)
    private Instant credentialsChangedAt; // 세션·토큰 시각(Instant)과 시간대 변환 없이 비교한다

    private LocalDateTime withdrawnAt;

    /** 권한은 요청마다 이 값으로 확인한다. 바꾸면 로그인한 상태에서도 다음 요청부터 적용된다(docs/13). */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role = Role.USER;

    protected Member() {
    }

    /** 이메일은 대소문자를 구분하지 않으므로 저장·비교 전에 이 형태로 맞춘다. */
    public static String normalizeEmail(String email) {
        return email.toLowerCase(Locale.ROOT);
    }

    public Member(String email, String password, String nickname) {
        this.email = email;
        this.password = password;
        this.nickname = nickname;
        this.credentialsChangedAt = Instant.now();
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

    public String getNickname() {
        return nickname;
    }

    public Instant getCredentialsChangedAt() {
        return credentialsChangedAt;
    }

    public boolean isWithdrawn() {
        return withdrawnAt != null;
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

    public void updateNickname(String nickname) {
        this.nickname = nickname;
    }

    public void changePassword(String encodedPassword) {
        this.password = encodedPassword;
        this.credentialsChangedAt = Instant.now();
    }

    /**
     * 탈퇴 처리. 글·댓글이 가리키는 행은 남기되, 이메일을 이메일 형식이 아닌 회원별 고유 값으로 바꿔
     * 같은 이메일로 다시 가입할 수 있게 하고, 로그인할 수 없는 비밀번호로 덮어쓴다.
     */
    public void withdraw(String unusableEncodedPassword) {
        this.email = WITHDRAWN_EMAIL_PREFIX + id;
        this.password = unusableEncodedPassword;
        this.nickname = WITHDRAWN_NICKNAME;
        this.withdrawnAt = LocalDateTime.now();
    }
}
