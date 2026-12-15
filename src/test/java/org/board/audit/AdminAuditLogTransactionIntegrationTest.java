package org.board.audit;

import org.board.audit.domain.AdminAuditAction;
import org.board.audit.domain.AdminAuditLog;
import org.board.audit.repository.AdminAuditLogRepository;
import org.board.audit.service.AdminAuditLogService;
import org.board.board.repository.BoardRepository;
import org.board.member.domain.Member;
import org.board.member.domain.Role;
import org.board.member.repository.MemberRepository;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.board.post.service.PostService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.IllegalTransactionStateException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/** 작업 기록(docs/40)은 작업과 같은 트랜잭션이다: 기록이 실패하면 작업도 되돌려지고, 트랜잭션 밖에서는 남길 수 없다. */
@SpringBootTest
class AdminAuditLogTransactionIntegrationTest {

    @Autowired
    AdminAuditLogService adminAuditLogService;
    @MockitoSpyBean
    AdminAuditLogRepository adminAuditLogRepository;
    @Autowired
    PostService postService;
    @Autowired
    PostRepository postRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    BoardRepository boardRepository;

    @Test
    void 기록이_실패하면_작업도_되돌려진다() {
        Member admin = new Member("admin@audit-tx.com", "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        Member user = memberRepository.save(new Member("user@audit-tx.com", "encoded", "회원"));
        Long postId = postRepository.save(new Post("제목", "본문", user,
                boardRepository.findByCode("FREE").orElseThrow())).getId();
        doThrow(new IllegalStateException("기록 실패")).when(adminAuditLogRepository).save(any(AdminAuditLog.class));

        assertThatThrownBy(() -> postService.delete("admin@audit-tx.com", postId))
                .isInstanceOf(IllegalStateException.class);

        assertThat(postRepository.existsById(postId)).isTrue();
    }

    @Test
    void 트랜잭션_밖에서는_남길_수_없다() {
        Member admin = memberRepository.save(new Member("admin2@audit-tx.com", "encoded", "관리자"));

        assertThatThrownBy(() -> adminAuditLogService.record(admin, AdminAuditAction.POST_PINNED, 1L, null))
                .isInstanceOf(IllegalTransactionStateException.class);
    }
}
