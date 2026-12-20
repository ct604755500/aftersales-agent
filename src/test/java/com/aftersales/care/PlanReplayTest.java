package com.aftersales.care;

import static org.junit.jupiter.api.Assertions.*;

import com.aftersales.care.agent.harness.AgentRelease;
import com.aftersales.care.application.aftersales.OpenCase;
import com.aftersales.care.application.catalog.*;
import com.aftersales.care.application.complaint.ClaimAction;
import com.aftersales.care.application.conversation.*;
import com.aftersales.care.application.model.Settlement;
import com.aftersales.care.domain.aftersales.ResponsePolicy;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.ontology.model.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** 用需求中的对话和业务规则做回归测试，检查助手回答以及数据库中实际发生的变化。 */
@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:care;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "care.job-delay=360000",
            "care.master-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        })
@Transactional
class PlanReplayTest {
    @Autowired JdbcTemplate db;
    @Autowired ConversationService chat;
    @Autowired AgentCatalog catalog;
    final Actor client = new Actor("client", "华东钣金", "customer"),
            staff = new Actor("service", "售后服务中心", "staff"),
            admin = new Actor("admin", "售后服务中心", "admin");

    @Autowired com.aftersales.care.application.aftersales.CaseService cases;

    /** 沿用原请求编号提交不同的预约时间时，系统应报告冲突，不能悄悄改约。 */
    @Test
    void noSilentlyChangedAppointmentOnReplay() {
        OpenCase request =
                new com.aftersales.care.application.aftersales.OpenCase(
                        "LH-003", "服务安排", List.of("维修"), "test-replay", null, "一般", "周一", "华东");
        db.update(
                "update sales_order set sla_hours=4 where sale_no=(select sale_no from sales_item where device='LH-003')");
        String id = cases.open(client, request);
        assertEquals(
                14400000L,
                db.queryForObject(
                        "select c.due_at-s.opened from claim c join service_case s on c.case_id=s.id where s.id=?",
                        Long.class,
                        id));
        assertEquals(id, cases.open(client, request));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        cases.open(
                                client,
                                new com.aftersales.care.application.aftersales.OpenCase(
                                        "LH-003",
                                        "服务安排",
                                        List.of("维修"),
                                        "test-replay",
                                        null,
                                        "一般",
                                        "周二",
                                        "华东")));
    }

    @Autowired org.springframework.web.context.WebApplicationContext context;
    @Autowired com.aftersales.care.api.security.SessionFilter filter;

    /** 通过 HTTP 接口检查请求格式、会话身份和访问权限。 */
    @Test
    void contractsAndSessionBoundary() throws Exception {
        MockMvc api =
                org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(
                                context)
                        .addFilters(filter)
                        .build();
        MockHttpServletRequestBuilder login =
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                                "/api/login")
                        .contentType("application/json")
                        .content("{\"username\":\"client\",\"password\":\"local-client\"}");
        assertEquals(403, api.perform(login).andReturn().getResponse().getStatus());
        assertEquals(
                401,
                api.perform(
                                org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                        .get("/api/claims"))
                        .andReturn()
                        .getResponse()
                        .getStatus());
        MockHttpSession session =
                (org.springframework.mock.web.MockHttpSession)
                        api.perform(login.header("X-Care", "1"))
                                .andReturn()
                                .getRequest()
                                .getSession(false);
        assertNotNull(session);
        for (String endpoint :
                List.of(
                        "agents/ontology",
                        "billing",
                        "billing/overview",
                        "jobs/policy",
                        "knowledge")) {
            MockHttpServletResponse response =
                    api.perform(
                                    org.springframework.test.web.servlet.request
                                            .MockMvcRequestBuilders.get("/api/" + endpoint)
                                            .session(session))
                            .andReturn()
                            .getResponse();
            assertEquals(400, response.getStatus(), endpoint);
            assertNotNull(response.getHeader("X-Trace-Id"));
            assertTrue(response.getContentAsString().contains("\"trace\""));
        }
        MockHttpServletResponse result =
                api.perform(
                                org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                        .get("/api/models")
                                        .session(session))
                        .andReturn()
                        .getResponse();
        assertEquals(200, result.getStatus());
        assertFalse(result.getContentAsString().contains("ciphertext"));
    }

    /** 客户同时表达多个诉求时，只排除被明确否定的那一项，并检查回答的依据。 */
    @Test
    void scopedNegationAndEvidence() {
        String release =
                db.queryForObject("select id from agent_release where code='care'", String.class);
        ChatResult r =
                chat.chat(
                        client,
                        new ChatRequest(
                                release, "negation-test", "", "一号车间不要维修，三号车间帮我申请维修", "rules", ""));
        assertEquals(1, r.plan().tasks().size());
        assertEquals("LH-003", r.plan().tasks().getFirst().device());
        ChatResult fee =
                chat.chat(
                        client,
                        new ChatRequest(
                                release, "evidence-test", "LH-001", "上次的维修费用我不同意", "rules", ""));
        assertTrue(fee.answer().contains("2000"));
        ChatResult refund =
                chat.chat(
                        client,
                        new ChatRequest(
                                release,
                                "refund-test",
                                "LH-001",
                                "修了三次还没好，我要退款，但先别取消原来的投诉",
                                "rules",
                                ""));
        assertTrue(refund.answer().contains("已完工维修 3 次"), refund.answer());
        assertTrue(refund.answer().contains("历史投诉 2 项"));
        assertEquals(Set.of("退款"), refund.plan().drafts());
    }

    /** 逐条重放方案中的客户提问，检查回答是否符合预期，以及对话有没有意外改动申请。 */
    @Test
    void originalConversations() throws Exception {
        List<Map<String, Object>> initial =
                db.queryForList("select id,revision,state from claim order by id");
        LinkedHashMap<String, ChatResult> results = new LinkedHashMap<String, ChatResult>();
        for (String line : Files.readAllLines(Path.of("docs/plan-replay.tsv")).subList(1, 15)) {
            String[] row = line.split("\t");
            boolean report = row[1].contains("insights");
            Actor actor = report ? staff : client;
            String release =
                    catalog.agents(actor).stream()
                            .filter(a -> (report ? "insights" : "care").equals(a.get("code")))
                            .findFirst()
                            .orElseThrow()
                            .get("id")
                            .toString();
            ChatResult r =
                    chat.chat(
                            actor,
                            new ChatRequest(release, "replay-" + row[2], "", row[3], "rules", ""));
            results.put(row[0], r);
        }
        assertEquals(initial, db.queryForList("select id,revision,state from claim order by id"));
        assertEquals(14, results.size());
        BusinessTask t = results.get("01a").plan().tasks().getFirst();
        assertTrue(t.result().contains("LH-001"), t.toString());
        assertEquals("LH-001", results.get("01b").device());
        assertTrue(results.get("01b").plan().drafts().isEmpty());
        assertFalse(results.get("02").plan().drafts().contains("维修"));
        assertTask(results, "02", "维修", "REMIND", "");
        assertTask(results, "02", "投诉", "CREATE", "");
        assertEquals("REPEATED_REPAIR", assertTask(results, "03", "退款", "CREATE", "").reason());
        assertTask(results, "04", "费用复核", "CREATE", "");
        assertTask(results, "05a", "维修", "CREATE", "");
        assertTask(results, "05b", "补充", "SUPPLEMENT", "");
        assertTask(results, "05b", "变更", "AMEND", "");
        assertTrue(
                assertTask(results, "05c", "变更", "AMEND", "")
                        .constraints()
                        .contains("REPAIR:DISPATCH:DENY"));
        assertTask(results, "06", "维修", "CREATE", "LH-001");
        assertTask(results, "06", "费用复核", "CREATE", "LH-002");
        assertTask(results, "06", "退款", "QUERY", "LH-005");
        assertTask(results, "07", "退款", "CANCEL", "");
        assertTask(results, "07", "维修", "CREATE", "");
        assertTask(results, "08", "升级", "ESCALATE", "");
        assertEquals("NEW_ISSUE", assertTask(results, "09", "维修", "CREATE", "").reason());
        assertTrue(results.get("10").answer().contains("30"));
        BusinessTask task = assertTask(results, "3.2", "退款", "CREATE", "");
        assertTrue(task.constraints().contains("COMPLAINT:CANCEL:DENY"));
        assertTrue(task.requiredFacts().containsAll(List.of("REPAIR_HISTORY", "SALES_ORDER")));
        assertTrue(task.confirmationRequired());
    }

    @Autowired com.aftersales.care.workflow.execution.JobRepository jobs;
    @Autowired com.aftersales.care.application.model.ModelService models;
    @Autowired com.aftersales.care.observability.metrics.UsageLedger ledger;
    @Autowired KnowledgeService knowledge;
    @Autowired ReleaseService releases;

    /** 检查待审核的助手版本不会提前生效，客户也看不到内部知识。 */
    @Test
    void noEarlyReleaseOrLeakingInternalKnowledge() {
        knowledge.add(admin, "退货申请", "退货业务联系商务专员");
        catalog.publish(
                admin,
                new AgentDefinition(
                        "office",
                        "内部",
                        "引用来源",
                        "查询",
                        "INTERNAL",
                        "SELECT",
                        false,
                        false,
                        true,
                        true));
        String id =
                catalog.agents(admin).stream()
                        .filter(row -> "office".equals(row.get("code")))
                        .findFirst()
                        .orElseThrow()
                        .get("id")
                        .toString();
        AgentRelease version = catalog.load(admin, id);
        assertThrows(IllegalArgumentException.class, () -> catalog.load(staff, id));
        assertThrows(IllegalArgumentException.class, () -> releases.submit(admin, id));
        assertThrows(
                IllegalArgumentException.class, () -> knowledge.retrieve(client, version, "退货"));
        assertTrue(knowledge.retrieve(admin, version, "退货").contains("商务专员"));
    }

    @Autowired com.aftersales.care.application.aftersales.ServiceDeadlines deadlines;
    @Autowired com.aftersales.care.application.complaint.ClaimService claims;

    /** 计算回复期限时，要考虑工作时间、暂停计时和联系客户的情况。 */
    @Test
    void workingCalendarPauseAndContact() {
        ResponsePolicy rule =
                new com.aftersales.care.domain.aftersales.ResponsePolicy(
                        0, 2, 8, 24, 48, true, "2026-12-21");
        long fri = java.time.Instant.parse("2026-12-18T15:00:00Z").toEpochMilli();
        long tue = java.time.Instant.parse("2026-12-21T17:00:00Z").toEpochMilli();
        assertEquals(tue, rule.deadline(fri, 2));
        assertEquals(7200000L, rule.remaining(fri, tue));
        assertThrows(IllegalArgumentException.class, () -> deadlines.save(staff, rule));
        deadlines.save(admin, rule);
        assertEquals(1, deadlines.read(admin).revision());
        assertThrows(IllegalArgumentException.class, () -> deadlines.save(admin, rule));
        String id =
                cases.open(
                                client,
                                new com.aftersales.care.application.aftersales.OpenCase(
                                        "LH-003", "申请", List.of("维修"), "sample-sla"))
                        + "-维修";
        ClaimAction pause =
                new com.aftersales.care.application.complaint.ClaimAction("暂停计时", "等客户确认时间", 0);
        assertThrows(IllegalArgumentException.class, () -> claims.act(staff, id, pause));
        claims.act(admin, id, pause);
        assertNull(db.queryForObject("select due_at from claim where id=?", Long.class, id));
        claims.act(
                admin,
                id,
                new com.aftersales.care.application.complaint.ClaimAction("恢复计时", "客户已确认", 1));
        long at = System.currentTimeMillis();
        db.update(
                "update response_clock set accept_by=?,contact_by=? where claim_id=?",
                at - 1000,
                at + 5000,
                id);
        jobs.warn(at);
        jobs.warn(at);
        claims.act(
                staff,
                id,
                new com.aftersales.care.application.complaint.ClaimAction("受理", "已接单", 2));
        claims.act(
                staff,
                id,
                new com.aftersales.care.application.complaint.ClaimAction("联系客户", "预约成功", 3));
        jobs.warn(at + 6000);
        assertEquals(
                List.of("未接单提醒"),
                db.queryForList(
                        "select action from service_notice where claim_id=? and action like '未%提醒'",
                        String.class, id));
    }

    /** 同一申请可以在不同时间点提醒。重复扫描同一个提醒时间点时只发一次。 */
    @Test
    void checkpointOncePerThreshold() {
        long now = System.currentTimeMillis();
        String cid =
                db.queryForObject(
                        "select id from claim where due_at is not null limit 1", String.class);
        db.update("update claim set due_at=? where id=?", now + 14400000, cid);
        jobs.warn(now);
        jobs.warn(now);
        jobs.warn(now + 10800000);
        jobs.warn(now + 10800000);
        assertEquals(
                2,
                db.queryForObject(
                        "select count(*) from service_notice where claim_id=? and action like '距截止%'",
                        Integer.class, cid));
    }

    /** 财务只能核对平台承担的费用，同一笔费用也不能重复入账。 */
    @Test
    void reconcileOnceOnlyPlatform() {
        Actor finance = new Actor("finance", "售后服务中心", "finance");
        Settlement entry =
                new com.aftersales.care.application.model.Settlement(
                        java.math.BigDecimal.ONE, "BILL-2");
        for (String id : List.of("system", "private")) {
            ledger.begin(id, "run", "client", id, "test", System.currentTimeMillis());
            ledger.finish(id, "UNKNOWN", null, null, System.currentTimeMillis());
        }
        assertThrows(IllegalArgumentException.class, () -> models.pending(admin));
        assertThrows(IllegalArgumentException.class, () -> models.settle(admin, "system", entry));
        assertThrows(
                IllegalArgumentException.class, () -> models.settle(finance, "private", entry));
        assertEquals(1, models.pending(finance).size());
        assertThrows(IllegalArgumentException.class, () -> models.overview(client));
        Map<String, Object> stats = models.overview(admin);
        assertEquals(1, ((List<?>) stats.get("users")).size());
        assertEquals(1, ((List<?>) stats.get("departments")).size());
        models.settle(finance, "system", entry);
        assertThrows(IllegalArgumentException.class, () -> models.settle(finance, "system", entry));
        assertTrue(models.pending(finance).isEmpty());
    }

    BusinessTask assertTask(
            Map<String, ChatResult> results,
            String scene,
            String kind,
            String action,
            String device) {
        List<BusinessTask> tasks = results.get(scene).plan().tasks();
        return tasks.stream()
                .filter(
                        t ->
                                t.kind().equals(kind)
                                        && t.action().equals(action)
                                        && (device.isEmpty() || t.device().equals(device)))
                .findFirst()
                .orElseThrow(() -> new AssertionError(scene + tasks));
    }
}
