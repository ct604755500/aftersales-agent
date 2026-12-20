package com.aftersales.care;

import static org.junit.jupiter.api.Assertions.*;

import com.aftersales.care.agent.harness.AgentEngine;
import com.aftersales.care.agent.harness.ModelResolver;
import com.aftersales.care.application.aftersales.CaseService;
import com.aftersales.care.application.aftersales.OpenCase;
import com.aftersales.care.application.catalog.AgentCatalog;
import com.aftersales.care.application.catalog.AgentDefinition;
import com.aftersales.care.application.complaint.ClaimAction;
import com.aftersales.care.application.complaint.ClaimService;
import com.aftersales.care.application.conversation.ChatRequest;
import com.aftersales.care.application.conversation.ChatResult;
import com.aftersales.care.application.conversation.ConversationService;
import com.aftersales.care.application.model.ModelService;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.domain.shared.Identifiers;
import com.aftersales.care.evaluation.runner.EvaluationRunner;
import com.aftersales.care.workflow.execution.JobRepository;
import com.aftersales.care.workflow.execution.WorkflowWorker;
import com.aftersales.care.workflow.recovery.JobRecovery;
import io.agentscope.core.message.*;
import io.agentscope.core.model.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;

/** 检查售后申请、权限、自动任务以及助手调用的主要业务规则。 */
@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:care;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "care.job-delay=360000",
            "care.master-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        })
@Transactional
class CareTest {
    @Autowired CaseService cases;
    @Autowired ClaimService claims;
    @Autowired com.aftersales.care.application.aftersales.EvidenceService evidence;

    private ClaimAction money(String op, int version, String value, String ref) {
        return new ClaimAction(
                op,
                "核对金额",
                version,
                null,
                null,
                null,
                new java.math.BigDecimal(value),
                ref,
                null,
                null,
                null,
                null,
                null,
                null);
    }

    @Autowired JobRecovery recovery;
    @Autowired JobRepository jobRepository;
    @Autowired JdbcTemplate db;
    @Autowired AgentCatalog catalog;
    @Autowired AgentEngine engine;
    @Autowired EvaluationRunner eval;
    @Autowired ConversationService conversation;
    @Autowired WorkflowWorker jobs;
    @Autowired ModelService models;
    @Autowired ModelResolver resolver;
    final Actor client = new Actor("client", "华东钣金", "customer"),
            other = new Actor("other", "新远制造", "customer"),
            staff = new Actor("service", "售后服务中心", "staff"),
            admin = new Actor("admin", "售后服务中心", "admin");

    OpenCase intake() {
        return new OpenCase("LH-003", "请安排维修并办理退款", List.of("维修", "退款"), "test-12345");
    }

    /** 同一服务单可以有多项申请。重复提交不新建服务单，处理其中一项也不应改变其他申请。 */
    @Test
    void independent() {
        OpenCase order = intake();
        String cid = cases.open(client, order);
        assertEquals(cid, cases.open(client, order));
        claims.act(client, cid + "-退款", new ClaimAction("撤回", "用户撤回", 0));
        assertEquals(
                "待受理",
                db.queryForObject("select state from claim where id=?", String.class, cid + "-维修"));
        assertTrue(claims.history(other, cid + "-退款").isEmpty());
        assertThrows(
                IllegalArgumentException.class,
                () -> claims.act(other, cid + "-维修", new ClaimAction("补充", "其他", 0)));
        assertThrows(
                IllegalArgumentException.class,
                () -> claims.act(client, cid + "-退款", new ClaimAction("撤回", "重放", 0)));
    }

    /** 按岗位办理退款，检查不能跳过的审批步骤。 */
    @Test
    void refund() {
        String id = cases.open(client, intake()) + "-退款";
        claims.act(staff, id, new ClaimAction("受理", "核对", 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> claims.act(staff, id, new ClaimAction("送审", "缺少材料", 1)));
        for (String cat : List.of("申请函", "验收记录", "异常证据"))
            evidence.upload(
                    client,
                    id,
                    cat,
                    ("%PDF-1.7 test-" + cat).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        claims.act(staff, id, money("送审", 1, "5200", null));
        assertThrows(
                IllegalArgumentException.class,
                () -> claims.act(client, id, new ClaimAction("批准", "冒充", 2)));
        claims.act(admin, id, new ClaimAction("批准", "主管", 2));
        assertThrows(
                IllegalArgumentException.class,
                () -> claims.act(admin, id, new ClaimAction("批准", "不能代批", 3)));
        int version = 3;
        for (String role : List.of("technical", "commercial", "finance"))
            claims.act(
                    new Actor(role, "售后服务中心", role), id, new ClaimAction("批准", "审核通过", version++));
        assertEquals(
                4,
                db.queryForObject(
                        "select count(*) from refund_decision where claim_id=?",
                        Integer.class,
                        id));
        assertEquals(
                "待付款核对", db.queryForObject("select state from claim where id=?", String.class, id));
        Actor finance = new Actor("finance", "售后服务中心", "finance");
        assertThrows(
                IllegalArgumentException.class,
                () -> claims.act(finance, id, money("登记到账", 6, "5199", "TX-006")));
        claims.act(finance, id, money("登记到账", 6, "5200", "TX-006"));
        assertThrows(
                IllegalArgumentException.class,
                () -> claims.act(client, id, new ClaimAction("撤回", "已支付", 7)));
        claims.act(client, id, new ClaimAction("确认", "已核对", 7));
        assertEquals(
                1,
                db.queryForObject("select count(*) from job where claim_id=?", Integer.class, id));
    }

    /** 运行内置评测，核对通过的用例数。 */
    @Test
    void evaluation() throws Exception {
        assertEquals(24, eval.evaluate(admin).get("passed"));
    }

    /** 模拟申请超时，检查定时任务如何处理这笔申请。 */
    @Test
    void sla() {
        String id = cases.open(client, intake()) + "-维修";
        db.update("update claim set due_at=1 where id=?", id);
        jobs.tick();
        jobs.tick();
        assertEquals(
                1,
                db.queryForObject("select count(*) from job where claim_id=?", Integer.class, id));
    }

    /** 客户不能拿其他企业的设备编号办理售后。 */
    @Test
    void scope() {
        OpenCase order = intake();
        assertThrows(IllegalArgumentException.class, () -> cases.open(other, order));
        assertThrows(
                IllegalArgumentException.class,
                () -> resolver.resolve(client, "a", "bogus", "bogus"));
    }

    /** 检查设备指代不清和用户明确说不需要某项服务时，助手如何处理。 */
    @Test
    void ambiguousDeviceAndNegation() {
        String release =
                db.queryForObject("select id from agent_release where code='care'", String.class);
        ChatResult response =
                conversation.chat(
                        client,
                        new ChatRequest(
                                release, "customer-1", "LH-001", "一号车间申请维修，二号车间申请退款", "rules", ""));
        assertEquals("", response.device());
        assertTrue(response.plan().drafts().isEmpty());
        ChatResult next =
                conversation.chat(
                        client,
                        new ChatRequest(release, "customer-1", "", "三号车间先别维修，帮我申请退款", "rules", ""));
        assertEquals("LH-003", next.device());
        assertEquals(Set.of("退款"), next.plan().drafts());
    }

    /** 客户没有原维修单号也能先投诉，是否超时留待核实，已有投诉则仍须避免重复申请。 */
    @Test
    void complaintDoesNotRequireProofOfDelay() {
        String release =
                db.queryForObject("select id from agent_release where code='care'", String.class);
        ChatRequest question =
                new ChatRequest(
                        release,
                        "complaint-1",
                        "LH-003",
                        "我上周就申请了维修，到现在都没人联系我，你们的售后服务到底是怎么做的？我要投诉。",
                        "rules",
                        "");
        ChatResult reply = conversation.chat(client, question);
        assertEquals(Set.of("投诉"), reply.plan().drafts());
        assertTrue(reply.answer().contains("原维修单号和承诺联系时间不是提交条件"));
        assertTrue(reply.answer().contains("判断是否超时需另行核对"));
        OpenCase complaint = new OpenCase("LH-003", "报修后未获联系", List.of("投诉"), Identifiers.id());
        cases.open(client, complaint);
        ChatResult repeated = conversation.chat(client, question);
        assertFalse(repeated.answer().contains("可以先提交投诉"));
        assertTrue(repeated.answer().contains("已有在途"));
    }

    /** 审批任务连续失败后停止重试。管理员可以重新安排执行，客户不能。 */
    @Test
    void failClosed() {
        String id = cases.open(client, intake()) + "-退款";
        jobRepository.enqueue(id, "aftersales_review", 1L);
        for (int i = 0; i < 5; i++) {
            db.update("update job set next_at=1 where claim_id=?", id);
            jobs.tick();
        }
        Map<String, Object> job = db.queryForMap("select * from job where claim_id=?", id);
        assertEquals("DEAD", job.get("status"));
        assertThrows(
                IllegalArgumentException.class,
                () -> recovery.retry(client, job.get("id").toString()));
        recovery.retry(admin, job.get("id").toString());
        assertEquals(
                "READY",
                db.queryForObject("select status from job where claim_id=?", String.class, id));
    }

    /** 同一助手可以发布多个版本，不同助手的使用权限要分别检查。 */
    @Test
    void scopedReleases() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        catalog.publish(
                                client, new AgentDefinition("private", "test", "test", "test")));
        catalog.publish(admin, new AgentDefinition("helper", "test", "test", "test"));
        catalog.publish(admin, new AgentDefinition("helper", "test", "v2", "test"));
        assertEquals(
                2,
                db.queryForObject(
                        "select count(*) from agent_release where code='helper'", Integer.class));
        String report =
                db.queryForObject(
                        "select id from agent_release where code='insights'", String.class);
        assertThrows(IllegalArgumentException.class, () -> catalog.load(client, report));
    }

    /** 用固定回答的模型验证助手能完成一次调用，无需连接真实模型服务。 */
    @Test
    void harness() throws Exception {
        String release =
                db.queryForObject("select id from agent_release where code='care'", String.class);
        Model model =
                new Model() {
                    public String getModelName() {
                        return "contract";
                    }

                    public Flux<ChatResponse> stream(
                            List<Msg> msgs, List<ToolSchema> tools, GenerateOptions opts) {
                        return Flux.just(
                                new ChatResponse(
                                        "stub",
                                        List.of(TextBlock.builder().text("receipt").build()),
                                        new ChatUsage(42, 1, 0.2),
                                        Map.of(),
                                        "stop"));
                    }
                };
        assertEquals(
                "receipt",
                engine.answer(
                        catalog.load(client, release),
                        client,
                        Identifiers.id(),
                        model,
                        "facts",
                        "测试",
                        s -> {}));
    }
}
