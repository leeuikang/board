package org.board.board.service;

import org.board.audit.service.AdminAuditLogService;
import org.board.board.dto.BoardCreateRequest;
import org.board.board.dto.BoardResponse;
import org.board.board.dto.BoardUpdateRequest;
import org.board.board.repository.BoardRepository;
import org.board.global.config.JpaAuditingConfig;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.domain.Role;
import org.board.member.repository.MemberRepository;
import org.board.post.domain.Post;
import org.board.post.repository.PostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 게시판 목록과 관리자의 게시판 관리(docs/23). 처음 게시판은 마이그레이션(V13)이 넣는다. */
@DataJpaTest
@Import({AdminAuditLogService.class, BoardService.class, JpaAuditingConfig.class})
class BoardServiceTest {

    static final String ADMIN = "admin@test.com";
    static final String USER = "user@test.com";

    @Autowired
    BoardService boardService;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    PostRepository postRepository;
    @Autowired
    MemberRepository memberRepository;

    Member user;

    @BeforeEach
    void setUp() {
        Member admin = new Member(ADMIN, "encoded", "관리자");
        admin.changeRole(Role.ADMIN);
        memberRepository.save(admin);
        user = memberRepository.save(new Member(USER, "encoded", "회원"));
    }

    private ErrorCode errorOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    @Test
    void 처음_게시판은_공지_자유_질문이고_공지만_관리자_전용이다() {
        assertThat(boardService.findAll()).extracting(BoardResponse::code, BoardResponse::name, BoardResponse::adminOnly)
                .containsExactly(tuple("NOTICE", "공지", true), tuple("FREE", "자유", false), tuple("QNA", "질문", false));
    }

    @Test
    void 관리자는_게시판을_만들고_목록_끝에_붙는다() {
        BoardResponse created = boardService.create(ADMIN, new BoardCreateRequest("EVENT", " 이벤트 ", true));

        assertThat(created).isEqualTo(new BoardResponse("EVENT", "이벤트", true));
        assertThat(boardService.findAll()).extracting(BoardResponse::code)
                .containsExactly("NOTICE", "FREE", "QNA", "EVENT");
    }

    @Test
    void 같은_코드로_만들면_409다() {
        assertThat(errorOf(() -> boardService.create(ADMIN, new BoardCreateRequest("FREE", "자유2", false))))
                .isEqualTo(ErrorCode.DUPLICATE_BOARD);
    }

    @Test
    void 관리자는_이름과_관리자_전용을_바꾸고_코드는_그대로다() {
        BoardResponse updated = boardService.update(ADMIN, "QNA", new BoardUpdateRequest("묻고 답하기", true));

        assertThat(updated).isEqualTo(new BoardResponse("QNA", "묻고 답하기", true));
        assertThat(boardRepository.findByCode("QNA")).get()
                .satisfies(b -> assertThat(b.getName()).isEqualTo("묻고 답하기"));
    }

    @Test
    void 글이_없는_게시판은_지워지고_글이_있으면_409다() {
        boardService.create(ADMIN, new BoardCreateRequest("EMPTY", "빈 게시판", false));
        postRepository.save(new Post("글", "본문", user, boardRepository.findByCode("QNA").orElseThrow()));

        boardService.delete(ADMIN, "EMPTY");

        assertThat(boardRepository.findByCode("EMPTY")).isEmpty();
        assertThat(errorOf(() -> boardService.delete(ADMIN, "QNA"))).isEqualTo(ErrorCode.BOARD_NOT_EMPTY);
        assertThat(boardRepository.findByCode("QNA")).isPresent();
    }

    @Test
    void 없는_게시판의_수정_삭제는_404다() {
        assertThat(errorOf(() -> boardService.update(ADMIN, "NONE", new BoardUpdateRequest("이름", false))))
                .isEqualTo(ErrorCode.BOARD_NOT_FOUND);
        assertThat(errorOf(() -> boardService.delete(ADMIN, "NONE"))).isEqualTo(ErrorCode.BOARD_NOT_FOUND);
    }

    @Test
    void 관리자가_아니면_403이고_없는_회원은_401이다() {
        assertThat(errorOf(() -> boardService.create(USER, new BoardCreateRequest("X", "x", false))))
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(errorOf(() -> boardService.update(USER, "FREE", new BoardUpdateRequest("x", false))))
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(errorOf(() -> boardService.delete(USER, "QNA"))).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(errorOf(() -> boardService.delete("none@test.com", "QNA"))).isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(boardService.findAll()).hasSize(3);
    }
}
