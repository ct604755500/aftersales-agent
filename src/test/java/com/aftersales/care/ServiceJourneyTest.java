package com.aftersales.care;

import static org.junit.jupiter.api.Assertions.*;

import com.aftersales.care.application.aftersales.*;
import com.aftersales.care.application.complaint.*;
import com.aftersales.care.application.quality.*;
import com.aftersales.care.domain.complaint.*;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.workflow.execution.*;
import com.aftersales.care.workflow.integration.ApprovalGateway;
import com.aftersales.care.workflow.node.WorkflowUpdates;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** 按客户提交申请、员工处理、主管审核和客服回访的顺序，检查各岗位能做的操作。 */
@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:care;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "care.job-delay=360000",
            "care.master-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        })
@Transactional
class ServiceJourneyTest {
    @Autowired CaseService cases;
    @Autowired ClaimService claims;
    @Autowired EvidenceService evidence;
    @Autowired JdbcTemplate db;
    @Autowired JobRepository jobs;
    @Autowired WorkflowUpdates updates;
    @Autowired QualityReports reports;
    final Actor customer = new Actor("client", "华东钣金", "customer"),
            stranger = new Actor("other", "新远制造", "customer"),
            staff = new Actor("service", "售后服务中心", "staff"),
            admin = new Actor("admin", "售后服务中心", "admin");

    /** 客户暂时给不出设备编号时也能先提交申请。重复提交同一请求应返回原服务单号。 */
    @Test
    void unknownOrder() {
        OpenCase request = new OpenCase(null, "请先受理费用争议", List.of("费用复核"), "unknown-1001");
        String order = cases.open(customer, request), cid = order + "-费用复核";
        assertEquals(order, cases.open(customer, request));
        assertTrue(
                claims.list(customer).stream()
                        .anyMatch(c -> c.id().equals(cid) && c.device() == null));
        assertFalse(claims.list(stranger).stream().anyMatch(c -> c.id().equals(cid)));
        assertThrows(
                IllegalArgumentException.class,
                () -> evidence.link(staff, cid, new LinkOrder("XY-001", 0)));
        evidence.link(customer, cid, new LinkOrder("LH-003", 0));
        assertEquals(order, cases.open(customer, request));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        cases.open(
                                customer,
                                new OpenCase(
                                        "LH-003",
                                        request.summary(),
                                        request.kinds(),
                                        request.requestId())));
        assertEquals(
                "LH-003",
                claims.list(customer).stream()
                        .filter(c -> cid.equals(c.id()))
                        .findFirst()
                        .orElseThrow()
                        .device());
    }

    /** 申请附带的证据只能由有权查看该申请的人读取。 */
    @Test
    void evidenceIsScoped() {
        String id =
                cases.open(customer, new OpenCase("LH-003", "报价异议", List.of("费用复核"), "fees-1002"))
                        + "-费用复核";
        byte[] bytes = "%PDF-1.7\n%%EOF".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        evidence.upload(customer, id, "报价单", bytes);
        assertEquals(List.of("收费凭证"), evidence.preflight(customer, id).get("missing"));
        String file =
                db.queryForObject(
                        "select id from service_attachment where claim_id=?", String.class, id);
        assertArrayEquals(bytes, evidence.file(staff, file).content());
        assertThrows(IllegalArgumentException.class, () -> evidence.file(stranger, file));
        assertThrows(
                IllegalArgumentException.class,
                () -> evidence.upload(customer, id, "其他", new byte[64]));
    }

    /** 客户可以针对一次维修另提投诉。升级投诉后，仍能查到它关联的原维修申请。 */
    @Test
    void differentRequests() {
        String base =
                cases.open(customer, new OpenCase("LH-003", "维修", List.of("维修"), "repair-1003"))
                        + "-维修";
        OpenCase extra = new OpenCase("LH-003", "迟迟没有联系", List.of("投诉"), "related-001", base);
        String complaint = cases.open(customer, extra) + "-投诉";
        claims.act(customer, complaint, new ClaimAction("升级", "请核查", 0));
        assertEquals(2, claims.history(customer, base).size());
        assertTrue(
                claims.list(customer).stream()
                        .anyMatch(c -> c.id().equals(complaint) && base.equals(c.sourceClaim())));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        cases.open(
                                stranger,
                                new OpenCase(
                                        "XY-001", "冒用关联", List.of("投诉"), "related-002", base)));
    }

    /** 任务已由其他执行者接手时，原执行者迟到的结果不能再改变处理进度。 */
    @Test
    void staleLeaseDoesNotAdvance() {
        String id =
                cases.open(customer, new OpenCase("LH-003", "退款", List.of("退款"), "refund-002"))
                        + "-退款";
        db.update("update claim set state='外部审批中' where id=?", id);
        jobs.enqueue(id, "aftersales_review", 1);
        String key = jobs.due(2).getFirst();
        LeasedJob previous = jobs.acquire(key, 2, 10).orElseThrow();
        LeasedJob current = jobs.acquire(key, 11, 25).orElseThrow();
        ApprovalGateway.Result pass = new ApprovalGateway.Result(key, "flow-1", "APPROVED");
        updates.reconcile(previous, pass, 12);
        assertEquals("外部审批中", jobsState(id));
        updates.reconcile(current, pass, 13);
        updates.reconcile(current, pass, 14);
        assertEquals("待付款核对", jobsState(id));
        assertEquals(2, claims.history(customer, id).size());
    }

    private String jobsState(String id) {
        return db.queryForObject("select state from claim where id=?", String.class, id);
    }

    /** 主管不能审批自己提交的申请。 */
    @Test
    void supervisorCannotSelfApprove() {
        Claim claim = new Claim("id", "case", "退款", "待审批", "主管", 2, null);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        ClaimTransition.decide(
                                claim,
                                admin,
                                "批准",
                                "自行通过",
                                new TransitionFacts(9, false, false, "admin", false)));
    }

    /** 维修完成后，客户不能代替工作人员登记回访结果。 */
    @Test
    void onlyStaffCanCompleteFollowUp() {
        Claim finished = new Claim("id", "case", "维修", "已完成", "客服", 5, null);
        TransitionFacts facts = new TransitionFacts(9, false, false, null, false);
        assertThrows(
                IllegalArgumentException.class,
                () -> ClaimTransition.decide(finished, customer, "回访", "伪造客服回访", facts));
        assertEquals("已完成", ClaimTransition.decide(finished, staff, "回访", "客户反馈正常", facts).state());
        assertFalse(new Actor("unknown", "售后服务中心", "unknown").staff());
    }

    /** 两个人在同一天生成日报，系统只保留一份。 */
    @Test
    void dailyReportIsIdempotent() {
        reports.generate(staff);
        reports.generate(admin);
        assertEquals(1, reports.list(staff).size());
        assertThrows(IllegalArgumentException.class, () -> reports.generate(customer));
    }
}
