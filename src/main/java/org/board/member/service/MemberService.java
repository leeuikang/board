package org.board.member.service;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.dto.MemberResponse;
import org.board.member.dto.MemberSignUpRequest;
import org.board.member.repository.MemberRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

@Service
@Transactional(readOnly = true)
public class MemberService {

    private static final int BCRYPT_MAX_BYTES = 72;

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;

    public MemberService(MemberRepository memberRepository, PasswordEncoder passwordEncoder) {
        this.memberRepository = memberRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public MemberResponse signUp(MemberSignUpRequest request) {
        if (request.password().getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new BusinessException(ErrorCode.PASSWORD_TOO_LONG);
        }
        if (memberRepository.existsByEmail(request.email())) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        try {
            Member member = memberRepository.saveAndFlush(new Member(
                    request.email(), passwordEncoder.encode(request.password()), request.nickname()));
            return MemberResponse.from(member);
        } catch (DataIntegrityViolationException e) { // 동시 가입으로 unique 제약에 걸린 경우
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
    }

    public MemberResponse findByEmail(String email) {
        return MemberResponse.from(memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED)));
    }
}
