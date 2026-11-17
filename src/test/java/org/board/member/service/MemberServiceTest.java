package org.board.member.service;

import org.board.global.config.JpaAuditingConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.MemberSignUpRequest;
import org.board.member.repository.MemberRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import({MemberService.class, JpaAuditingConfig.class, MemberServiceTest.EncoderConfig.class})
class MemberServiceTest {

    @TestConfiguration
    static class EncoderConfig {
        @Bean
        BCryptPasswordEncoder passwordEncoder() {
            return new BCryptPasswordEncoder();
        }
    }

    @Autowired
    MemberService memberService;

    @Autowired
    MemberRepository memberRepository;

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
}
