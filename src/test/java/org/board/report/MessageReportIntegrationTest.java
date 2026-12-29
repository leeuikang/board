package org.board.report;

import jakarta.persistence.EntityManagerFactory;
import org.board.audit.domain.AdminAuditAction;
import org.board.audit.domain.AdminAuditLog;
import org.board.audit.repository.AdminAuditLogRepository;
import org.board.member.MemberFixtures;
import org.board.report.dto.ReportResolveRequest;
import org.board.report.service.MessageReportService;
import org.board.report.service.ReportResolveService;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 쪽지 신고(docs/57). 목록은 전체 신고를 보여주므로 테스트마다 신고를 비우고 시작한다. */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class MessageReportIntegrationTest {

    private static final String ADMIN_URL = "/api/admin/reports/messages";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    EntityManagerFactory entityManagerFactory;
    @Autowired
    MessageReportService messageReportService;
    @Autowired
    ReportResolveService reportResolveService;
    @MockitoSpyBean
    AdminAuditLogRepository adminAuditLogRepository;

    private record User(long id, String email, MockHttpSession session) {
    }

    @BeforeEach
    void clearReports() {
        jdbcTemplate.update("delete from message_report");
    }

    private User unverified(String email) throws Exception {
        mockMvc.perform(post("/api/members").contentType(MediaType.APPLICATION_JSON).content("""
                {"email": "%s", "password": "password1", "nickname": "%s"}
                """.formatted(email, email.substring(0, email.indexOf('@'))))).andExpect(status().isCreated());
        MockHttpSession session = (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"email": "%s", "password": "password1"}
                                """.formatted(email)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        return new User(jdbcTemplate.queryForObject("select id from member where email = ?", Long.class, email),
                email, session);
    }

    private User user(String email) throws Exception {
        User user = unverified(email);
        MemberFixtures.verifyEmail(jdbcTemplate, email);
        return user;
    }

    private User admin(String email) throws Exception {
        User user = user(email);
        jdbcTemplate.update("update member set role = 'ADMIN' where id = ?", user.id());
        return user;
    }

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.session(user.session()));
    }

    private ResultActions send(User from, User to, String content) throws Exception {
        return as(from, post("/api/messages").contentType(MediaType.APPLICATION_JSON)
                .content("{\"recipientId\": %d, \"content\": \"%s\"}".formatted(to.id(), content)));
    }

    /** 보내기 한도와 무관하게 행을 바로 넣는다. */
    private long message(User from, User to, String content) {
        jdbcTemplate.update("insert into message (created_at, updated_at, sender_id, recipient_id, content) "
                + "values (current_timestamp, current_timestamp, ?, ?, ?)", from.id(), to.id(), content);
        return jdbcTemplate.queryForObject("select max(id) from message where sender_id = ? and recipient_id = ?",
                Long.class, from.id(), to.id());
    }

    private ResultActions report(User user, long messageId, String body) throws Exception {
        return as(user, post("/api/messages/" + messageId + "/reports")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions report(User user, long messageId) throws Exception {
        return report(user, messageId, "{\"reason\": \"ABUSE\"}");
    }

    private long reported(User from, User to) throws Exception {
        long id = message(from, to, "나쁜 말");
        report(to, id).andExpect(status().isNoContent());
        return id;
    }

    private ResultActions list(User admin) throws Exception {
        return as(admin, get(ADMIN_URL));
    }

    private ResultActions dismiss(User admin, long messageId) throws Exception {
        return as(admin, post(ADMIN_URL + "/" + messageId + "/dismiss"));
    }

    private ResultActions resolve(User admin, long messageId, String body) throws Exception {
        return as(admin, post(ADMIN_URL + "/" + messageId + "/resolve")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions remove(User user, long messageId) throws Exception {
        return as(user, delete("/api/messages/" + messageId));
    }

    private ResultActions withdraw(User user) throws Exception {
        return as(user, delete("/api/members/me").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\": \"password1\"}"));
    }

    private Map<String, Object> reportRow(long messageId) {
        return jdbcTemplate.queryForMap("select * from message_report where message_id = ?", messageId);
    }

    private long notifications(User user) {
        return jdbcTemplate.queryForObject("select count(*) from notification where recipient_id = ?",
                Long.class, user.id());
    }

    private static int statusOf(ResultActions result) {
        return result.andReturn().getResponse().getStatus();
    }

    private static List<Integer> runTogether(List<Callable<Integer>> tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> task : tasks) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(20, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 받은_쪽지를_신고하면_관리자_목록에_최근_신고_순으로_나온다() throws Exception {
        User admin = admin("admin@mr-list.com");
        User a = user("a@mr-list.com");
        User b = user("b@mr-list.com");
        long first = message(a, b, "첫째");
        long second = message(a, b, "둘째");
        message(a, b, "신고하지 않음");
        report(b, second, "{\"reason\": \"ETC\", \"detail\": \"  계속 보내요  \"}").andExpect(status().isNoContent());
        report(b, first).andExpect(status().isNoContent());

        list(admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].messageId", contains((int) first, (int) second)))
                .andExpect(jsonPath("$.content[1].sender").value("a"))
                .andExpect(jsonPath("$.content[1].senderId").value(a.id()))
                .andExpect(jsonPath("$.content[1].content").value("둘째"))
                .andExpect(jsonPath("$.content[1].sentAt").exists())
                .andExpect(jsonPath("$.content[1].reason").value("ETC"))
                .andExpect(jsonPath("$.content[1].detail").value("계속 보내요"))
                .andExpect(jsonPath("$.content[1].reportedAt").exists())
                .andExpect(jsonPath("$.content[1].length()").value(8)); // 신고한 회원은 보여주지 않는다
        // 신고해도 읽음으로 바뀌지 않고 보낸 회원에게 드러나지 않는다
        as(a, get("/api/members/me/messages/sent")).andExpect(jsonPath("$.content[2].read").value(false))
                .andExpect(jsonPath("$.content[2].length()").value(6));
        assertThat(notifications(a)).isZero();
    }

    @Test
    void 신고할_수_없는_경우의_상태_코드() throws Exception {
        User admin = admin("admin@mr-errors.com");
        User a = user("a@mr-errors.com");
        User b = user("b@mr-errors.com");
        User other = user("other@mr-errors.com");
        long id = message(a, b, "쪽지");

        report(b, id, "{}").andExpect(status().isBadRequest());
        report(b, id, "{\"reason\": \"ETC\", \"detail\": \" \"}").andExpect(status().isBadRequest());
        report(a, id).andExpect(status().isNotFound()); // 보낸 쪽지
        report(other, id).andExpect(status().isNotFound());
        report(admin, id).andExpect(status().isNotFound()); // 남의 쪽지는 관리자도 404
        report(b, 999_999_999L).andExpect(status().isNotFound());

        report(b, id).andExpect(status().isNoContent());
        report(b, id).andExpect(status().isConflict());
        dismiss(admin, id).andExpect(status().isNoContent());
        report(b, id).andExpect(status().isConflict()); // 처리된 뒤에도 한 번만

        long removed = message(a, b, "지울 쪽지");
        remove(b, removed).andExpect(status().isNoContent());
        report(b, removed).andExpect(status().isNotFound());
    }

    @Test
    void 정지된_회원과_미인증_회원도_신고할_수_있다() throws Exception {
        User a = user("a@mr-allowed.com");
        User suspended = user("suspended@mr-allowed.com");
        User unverified = unverified("unverified@mr-allowed.com");
        jdbcTemplate.update("update member set suspended = true, suspended_at = current_timestamp, suspension_reason = '사유' where id = ?",
                suspended.id());
        send(suspended, a, "정지 확인").andExpect(status().isForbidden());

        report(suspended, message(a, suspended, "쪽지")).andExpect(status().isNoContent());
        report(unverified, message(a, unverified, "쪽지")).andExpect(status().isNoContent());
    }

    @Test
    void 관리자가_아니면_403이고_신고되지_않은_쪽지는_관리자에게도_404다() throws Exception {
        User admin = admin("admin@mr-admin.com");
        User a = user("a@mr-admin.com");
        User b = user("b@mr-admin.com");
        long reported = reported(a, b);
        long unreported = message(a, b, "신고되지 않음");

        list(b).andExpect(status().isForbidden());
        dismiss(b, reported).andExpect(status().isForbidden());
        resolve(b, reported, "{}").andExpect(status().isForbidden());

        dismiss(admin, unreported).andExpect(status().isNotFound());
        resolve(admin, unreported, "{}").andExpect(status().isNotFound());
        resolve(admin, unreported, "{\"suspendDays\": 7, \"reason\": \"사유\"}").andExpect(status().isNotFound());
        resolve(admin, reported, "{\"suspendDays\": 7}").andExpect(status().isBadRequest());
        resolve(admin, reported, "{\"reason\": \"사유\"}").andExpect(status().isBadRequest());
    }

    @Test
    void 관리자는_자기가_보낸_쪽지의_신고를_보거나_처리할_수_없고_다른_관리자는_할_수_있다() throws Exception {
        User sender = admin("sender@mr-own.com");
        User other = admin("other@mr-own.com");
        User b = user("b@mr-own.com");
        long id = reported(sender, b);

        list(sender).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        dismiss(sender, id).andExpect(status().isNotFound());
        resolve(sender, id, "{}").andExpect(status().isNotFound());
        resolve(sender, id, "{\"suspendDays\": 7, \"reason\": \"사유\"}").andExpect(status().isNotFound());
        assertThat(reportRow(id).get("processed_at")).isNull();

        list(other).andExpect(jsonPath("$.content[0].messageId").value(id));
        dismiss(other, id).andExpect(status().isNoContent());
        dismiss(sender, id).andExpect(status().isNotFound()); // 처리된 뒤에도 409로 드러내지 않는다
    }

    @Test
    void 기각하거나_승인하면_목록에서_사라지고_다시_처리하면_409이며_알림의_모양이_같다() throws Exception {
        User admin = admin("admin@mr-process.com");
        User a = user("a@mr-process.com");
        User b = user("b@mr-process.com");
        for (boolean approve : new boolean[]{false, true}) {
            long id = reported(a, b);
            if (approve) {
                resolve(admin, id, "{}").andExpect(status().isOk())
                        .andExpect(jsonPath("$.resolvedCount").value(1))
                        .andExpect(jsonPath("$.suspension").value("NONE"))
                        .andExpect(jsonPath("$.suspendedUntil").value(nullValue()));
            } else {
                dismiss(admin, id).andExpect(status().isNoContent());
            }

            list(admin).andExpect(jsonPath("$.totalElements").value(0));
            dismiss(admin, id).andExpect(status().isConflict());
            resolve(admin, id, "{}").andExpect(status().isConflict());
            as(b, get("/api/members/me/notifications"))
                    .andExpect(jsonPath("$.totalElements").value(approve ? 2 : 1))
                    .andExpect(jsonPath("$.content[0].type").value("REPORT_PROCESSED"))
                    .andExpect(jsonPath("$.content[0].report.target").value("MESSAGE"))
                    .andExpect(jsonPath("$.content[0].report.reason").value("ABUSE"))
                    .andExpect(jsonPath("$.content[0].postId").value(nullValue()))
                    .andExpect(jsonPath("$.content[0].actorId").value(nullValue()));
        }
        // 승인해도 쪽지는 그대로다
        as(b, get("/api/members/me/messages/received")).andExpect(jsonPath("$.totalElements").value(2));
        assertThat(notifications(a)).isZero();
    }

    @Test
    void 정지와_함께_승인하면_보낸_회원이_쪽지를_보낼_수_없다() throws Exception {
        User admin = admin("admin@mr-suspend.com");
        User otherAdmin = admin("other@mr-suspend.com");
        User a = user("a@mr-suspend.com");
        User gone = user("gone@mr-suspend.com");
        User b = user("b@mr-suspend.com");
        String week = "{\"suspendDays\": 7, \"reason\": \"괴롭힘\"}";

        resolve(admin, reported(a, b), week).andExpect(status().isOk())
                .andExpect(jsonPath("$.suspension").value("APPLIED"))
                .andExpect(jsonPath("$.suspendedUntil").exists());
        send(a, b, "또 보냄").andExpect(status().isForbidden());

        resolve(admin, reported(a, b), "{\"suspendDays\": 1, \"reason\": \"괴롭힘\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.suspension").value("KEPT"));

        long fromAdmin = reported(otherAdmin, b);
        resolve(admin, fromAdmin, week).andExpect(status().isForbidden());
        assertThat(reportRow(fromAdmin).get("processed_at")).isNull();

        long fromGone = reported(gone, b);
        withdraw(gone).andExpect(status().isNoContent());
        list(admin).andExpect(jsonPath("$.content[0].sender").value("탈퇴한 회원"))
                .andExpect(jsonPath("$.content[0].senderId").value(nullValue()))
                .andExpect(jsonPath("$.content[0].content").value("나쁜 말"));
        resolve(admin, fromGone, week).andExpect(status().isOk())
                .andExpect(jsonPath("$.suspension").value("SKIPPED_WITHDRAWN"));
    }

    @Test
    void 신고한_뒤_양쪽이_지우거나_탈퇴해도_관리자가_처리한다() throws Exception {
        User admin = admin("admin@mr-gone.com");
        User a = user("a@mr-gone.com");
        User b = user("b@mr-gone.com");
        long deleted = reported(a, b);
        remove(a, deleted).andExpect(status().isNoContent());
        remove(b, deleted).andExpect(status().isNoContent());
        assertThat(jdbcTemplate.queryForObject("select count(*) from message where id = ?", Long.class, deleted)).isZero();
        list(admin).andExpect(jsonPath("$.content[0].content").value("나쁜 말"));
        resolve(admin, deleted, "{}").andExpect(status().isOk());

        long left = reported(a, b);
        long before = notifications(b);
        withdraw(b).andExpect(status().isNoContent());
        withdraw(a).andExpect(status().isNoContent());
        dismiss(admin, left).andExpect(status().isNoContent());
        assertThat(before).isOne();
        assertThat(notifications(b)).as("탈퇴한 회원에게는 알리지 않는다").isZero();
    }

    @Test
    void 작업_기록과_보안_로그에_남고_쪽지_내용과_설명은_남지_않는다(CapturedOutput output) throws Exception {
        User admin = admin("admin@mr-audit.com");
        User a = user("a@mr-audit.com");
        User b = user("b@mr-audit.com");
        long dismissed = message(a, b, "비밀내용");
        long resolved = message(a, b, "비밀내용");
        for (long id : List.of(dismissed, resolved)) {
            report(b, id, "{\"reason\": \"ETC\", \"detail\": \"비밀설명\"}").andExpect(status().isNoContent());
        }
        dismiss(admin, dismissed).andExpect(status().isNoContent());
        resolve(admin, resolved, "{\"suspendDays\": 7, \"reason\": \"사유\"}").andExpect(status().isOk());

        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "select action, target_type, target_id, detail from admin_audit_log where admin_id = ? order by id",
                admin.id());
        assertThat(logs).extracting(l -> l.get("action"))
                .containsExactly("MESSAGE_REPORTS_DISMISSED", "MEMBER_SUSPENDED", "MESSAGE_REPORTS_RESOLVED");
        assertThat(logs.get(0)).containsEntry("target_type", "MESSAGE")
                .containsEntry("target_id", String.valueOf(dismissed)).containsEntry("detail", "count=1");
        assertThat(logs.get(2)).containsEntry("target_id", String.valueOf(resolved));
        assertThat((String) logs.get(2).get("detail")).startsWith("count=1, until=");
        assertThat(output)
                .contains("event=MESSAGE_REPORTS_DISMISSED adminId=" + admin.id() + " messageId=" + dismissed)
                .contains("event=MESSAGE_REPORTS_RESOLVED adminId=" + admin.id() + " messageId=" + resolved)
                .doesNotContain("비밀내용").doesNotContain("비밀설명");
    }

    @Test
    void 작업_기록이_실패하면_처리와_정지와_알림도_되돌려진다() throws Exception {
        User admin = admin("admin@mr-tx.com");
        User a = user("a@mr-tx.com");
        User b = user("b@mr-tx.com");
        long id = reported(a, b);
        doThrow(new IllegalStateException("기록 실패")).when(adminAuditLogRepository)
                .save(argThat((AdminAuditLog log) -> log != null
                        && (log.getAction() == AdminAuditAction.MESSAGE_REPORTS_RESOLVED
                        || log.getAction() == AdminAuditAction.MESSAGE_REPORTS_DISMISSED)));

        assertThatThrownBy(() -> reportResolveService.resolveMessage(admin.email(), id,
                new ReportResolveRequest(7, "사유"))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> messageReportService.dismiss(admin.email(), id))
                .isInstanceOf(IllegalStateException.class);

        assertThat(reportRow(id).get("processed_at")).isNull();
        assertThat(jdbcTemplate.queryForMap("select suspended from member where id = ?", a.id()).get("suspended"))
                .isEqualTo(false);
        assertThat(notifications(b)).isZero();
    }

    @Test
    void 처리된_지_90일이_지난_신고만_내용과_설명을_비운다() throws Exception {
        User admin = admin("admin@mr-clean.com");
        User a = user("a@mr-clean.com");
        User b = user("b@mr-clean.com");
        LocalDateTime now = LocalDateTime.now();
        long old = message(a, b, "오래됨");
        report(b, old, "{\"reason\": \"ETC\", \"detail\": \"설명\"}").andExpect(status().isNoContent());
        long recent = message(a, b, "나쁜 말");
        long pending = message(a, b, "나쁜 말");
        for (long id : List.of(recent, pending)) {
            report(b, id, "{\"reason\": \"ETC\", \"detail\": \"설명\"}").andExpect(status().isNoContent());
        }
        dismiss(admin, old).andExpect(status().isNoContent());
        dismiss(admin, recent).andExpect(status().isNoContent());
        jdbcTemplate.update("update message_report set processed_at = ? where message_id = ?", now.minusDays(91), old);
        jdbcTemplate.update("update message_report set processed_at = ? where message_id = ?", now.minusDays(89), recent);
        jdbcTemplate.update("update message_report set created_at = ? where message_id = ?", now.minusDays(200), pending);

        assertThat(messageReportService.clearOldContent(now)).isEqualTo(1);
        assertThat(messageReportService.clearOldContent(now)).isZero();

        assertThat(reportRow(old)).containsEntry("content", null).containsEntry("detail", null);
        assertThat(reportRow(recent)).containsEntry("content", "나쁜 말").containsEntry("detail", "설명");
        assertThat(reportRow(pending)).containsEntry("content", "나쁜 말").containsEntry("detail", "설명");
        report(b, old).andExpect(status().isConflict()); // 행은 남아 다시 신고할 수 없다
    }

    @Test
    void 신고와_지우기가_겹쳐도_500이_없다() throws Exception {
        User a = user("a@mr-race-delete.com");
        User b = user("b@mr-race-delete.com");
        for (int round = 0; round < 20; round++) {
            long id = message(a, b, "쪽지");
            remove(a, id).andExpect(status().isNoContent()); // b가 지우면 행이 없어진다
            List<Integer> statuses = runTogether(List.of(() -> statusOf(report(b, id)), () -> statusOf(remove(b, id))));

            assertThat(statuses.get(0)).as("round %d", round).isIn(204, 404);
            assertThat(statuses.get(1)).as("round %d", round).isEqualTo(204);
            assertThat(jdbcTemplate.queryForObject("select count(*) from message_report where message_id = ?",
                    Integer.class, id)).isEqualTo(statuses.get(0) == 204 ? 1 : 0);
        }
    }

    @Test
    void 같은_쪽지를_동시에_신고해도_하나만_저장된다() throws Exception {
        User a = user("a@mr-race-twice.com");
        User b = user("b@mr-race-twice.com");
        for (int round = 0; round < 10; round++) {
            long id = message(a, b, "쪽지");
            assertThat(runTogether(List.of(() -> statusOf(report(b, id)), () -> statusOf(report(b, id)))))
                    .as("round %d", round).containsExactlyInAnyOrder(204, 409);
        }
    }

    @Test
    void 기각과_승인이_겹치면_한쪽만_처리된다() throws Exception {
        User admin = admin("admin@mr-race-process.com");
        User a = user("a@mr-race-process.com");
        User b = user("b@mr-race-process.com");
        for (int round = 0; round < 20; round++) {
            long id = reported(a, b);
            jdbcTemplate.update("update member set suspended = false where id = ?", a.id());
            List<Integer> statuses = runTogether(List.of(() -> statusOf(dismiss(admin, id)),
                    () -> statusOf(resolve(admin, id, "{\"suspendDays\": 7, \"reason\": \"사유\"}"))));

            assertThat(statuses).as("round %d", round).isIn(List.of(204, 409), List.of(409, 200));
            assertThat(jdbcTemplate.queryForObject("select suspended from member where id = ?", Boolean.class, a.id()))
                    .as("round %d: 승인했을 때만 정지된다", round).isEqualTo(statuses.get(1) == 200);
            assertThat(notifications(b)).as("round %d", round).isEqualTo(round + 1);
        }
    }

    @Test
    void 서로의_쪽지를_동시에_신고해도_500이_없다() throws Exception {
        User a = user("a@mr-race-cross.com");
        User b = user("b@mr-race-cross.com");
        for (int round = 0; round < 20; round++) {
            long toB = message(a, b, "쪽지");
            long toA = message(b, a, "쪽지");
            assertThat(runTogether(List.of(() -> statusOf(report(b, toB)), () -> statusOf(report(a, toA)))))
                    .as("round %d", round).containsOnly(204);
        }
    }

    @Test
    void 목록의_쿼리_수는_신고_수와_상관없이_같다() throws Exception {
        User admin = admin("admin@mr-query.com");
        User b = user("b@mr-query.com");
        for (int i = 0; i < 6; i++) {
            reported(user("sender" + i + "@mr-query.com"), b);
        }

        assertThat(queryCount(admin, 5)).isEqualTo(queryCount(admin, 1));
    }

    private long queryCount(User admin, int size) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            as(admin, get(ADMIN_URL).param("size", String.valueOf(size)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(size));
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }
}
