package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.domain.shared.BusinessRules.check;
import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.application.aftersales.*;
import com.aftersales.care.application.complaint.ClaimAction;
import com.aftersales.care.domain.complaint.Claim;
import com.aftersales.care.domain.identity.Actor;
import java.math.BigDecimal;
import java.util.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 把一项申请与对应的订单行、工程师、维修结果、审批意见和实际退款记录关联起来。 */
@Repository
@RequiredArgsConstructor
public class JdbcFulfilmentStore implements FulfilmentStore {
    private final JdbcTemplate db;

    /** 先检查用户能否查看这台设备，再按购买企业和销售单号查订单。尚未同步的数据返回空列表。 */
    public Map<String, Object> dossier(Actor actor, String device) {
        List<String> companies =
                db.queryForList(
                        "select company from equipment where id=? and (company=? or ?)",
                        String.class,
                        device,
                        actor.company(),
                        actor.staff());
        check(!companies.isEmpty(), "设备不可见");
        String company = companies.getFirst();
        LinkedHashMap<String, Object> data = new LinkedHashMap<String, Object>();
        data.put(
                "sale",
                db.queryForList(
                        """
 select s.sale_no,s.purchased,s.contract_no,s.terms,s.sla_hours,i.line_no,i.model,i.amount,i.delivered,i.accepted
 from equipment e join sales_item i on i.device=e.id and i.sale_no=e.sale_no join sales_order s on s.sale_no=i.sale_no
 join customer_account a on a.id=s.account_id and a.company=e.company where e.id=? and e.company=?
 """,
                        device,
                        company));
        data.put(
                "repairs",
                db.queryForList(
                        """
 select w.id,w.claim_id,w.stage,w.scheduled,w.finished,f.display_name as engineer,r.conclusion,r.parts,r.hours,r.fee,r.quote_confirmed
 from service_case s join claim c on c.case_id=s.id join repair_order w on w.claim_id=c.id
 left join field_engineer f on f.id=w.engineer_id left join repair_result r on r.work_id=w.id
 where s.device=? and s.company=? order by w.created desc
 """,
                        device,
                        company));
        data.put(
                "complaints",
                db.queryForList(
                        "select d.*,c.state from complaint_detail d join claim c on c.id=d.claim_id join service_case s on c.case_id=s.id where s.device=? and s.company=? order by c.updated desc",
                        device,
                        company));
        data.put(
                "refunds",
                db.queryForList(
                        "select c.id,c.state,r.requested,r.approved,t.amount,t.reference_no,t.happened from claim c join service_case s on s.id=c.case_id left join return_request r on r.claim_id=c.id left join refund_transfer t on t.claim_id=c.id where c.kind='退款' and s.device=? and s.company=? order by c.updated desc",
                        device,
                        company));
        return data;
    }

    /** 列出申请详情及可选联系人。调用前须先检查用户权限，联系人只包括这家企业当前授权的人员。 */
    public Map<String, Object> detail(String claim) {
        LinkedHashMap<String, Object> data = new LinkedHashMap<String, Object>();
        data.put(
                "clock",
                db.queryForList(
                        "select pause_at,accepted,contacted from response_clock where claim_id=?",
                        claim));
        data.put(
                "arrangement",
                db.queryForList(
                        "select p.* from service_profile p join claim c on c.case_id=p.case_id where c.id=?",
                        claim));
        data.put(
                "contacts",
                db.queryForList(
                        "select x.id,x.display_name,x.contact_role from customer_contact x join customer_account a on a.id=x.account_id join service_case s on s.company=a.company join claim c on c.case_id=s.id where c.id=? and x.authorized=true",
                        claim));
        data.put(
                "reviews",
                db.queryForList(
                        "select * from refund_decision where claim_id=? order by happened", claim));
        data.put(
                "returns", db.queryForList("select * from return_request where claim_id=?", claim));
        data.put(
                "notices",
                db.queryForList(
                        "select action,happened from service_notice where claim_id=? order by happened desc",
                        claim));
        data.put(
                "handling",
                db.queryForList(
                        "select * from complaint_action where claim_id=? order by happened",
                        claim));
        data.put(
                "followups",
                db.queryForList(
                        "select * from followup_result where claim_id=? order by happened", claim));
        return data;
    }

    /** 只读取申请所属企业为该设备签订的合同时限。查不到设备或合同时，由调用方采用默认时限。 */
    public Optional<Integer> responseHours(String caseId) {
        return db
                .queryForList(
                        "select o.sla_hours from service_case s join sales_item i on s.device=i.device join sales_order o on o.sale_no=i.sale_no join customer_account a on a.id=o.account_id and a.company=s.company where s.id=?",
                        Integer.class,
                        caseId)
                .stream()
                .findFirst();
    }

    /** 同一张服务单共用一份服务地点、生产影响和预约安排，避免各项申请填写不同的上门时间。 */
    public void profile(String number, OpenCase order) {
        db.update(
                "insert into service_profile values(?,null,'上门',?,?,?)",
                number,
                Objects.toString(order.impact(), "一般"),
                order.site(),
                order.expected());
    }

    /** 维修申请安排工单，退换申请登记商品处理要求。投诉按停产影响和同一企业同一设备的历史投诉次数确定优先级。 */
    public void create(String cid, String kind, String company, String category, long now) {
        switch (kind) {
            case "维修" -> assign(cid, company, now);
            case "投诉" -> {
                int prior =
                        db.queryForObject(
                                "select count(*) from claim c join service_case s on c.case_id=s.id where c.kind='投诉' and c.id<>? and s.company=? and s.device=(select t.device from service_case t join claim x on t.id=x.case_id where x.id=?)",
                                Integer.class,
                                cid,
                                company,
                                cid);
                boolean urgent =
                        prior >= 2
                                || db.queryForObject(
                                                "select count(*) from service_profile p join claim c on p.case_id=c.case_id where c.id=? and p.impact='停产'",
                                                Integer.class,
                                                cid)
                                        > 0;
                db.update(
                        "insert into complaint_detail values(?,?,?,0,?)",
                        cid,
                        category,
                        urgent ? "高" : "普通",
                        db.queryForObject("select due_at from claim where id=?", Long.class, cid));
                if (urgent)
                    db.update(
                            "update claim set assignee='售后主管',due_at=least(due_at,?) where id=?",
                            now + 7200000L,
                            cid);
                db.update(
                        "update complaint_detail set promise_at=(select due_at from claim where id=?) where claim_id=?",
                        cid,
                        cid);
            }
            case "退款", "换货" -> db.update("insert into return_request(claim_id) values(?)", cid);
            default -> {
                /* 费用复核走普通审批流程，无需额外创建维修工单或退换记录。 */
            }
        }
    }

    /** 从当地能维修的工程师中，优先选择在手工单占个人容量比例最低的人。 选人时锁定候选记录，避免同时超额派单。没有合适人选就先保留为待调度。 */
    private void assign(String cid, String company, long now) {
        List<Map<String, Object>> people =
                db.queryForList(
                        "select id,capacity from field_engineer where region=(select region from customer_account where company=?) and active=true and capability='维修' order by id for update",
                        company);
        String chosen = null;
        double best = 1;
        for (Map<String, Object> row : people) {
            double load =
                    db.queryForObject(
                                    "select count(*) from repair_order where engineer_id=? and finished is null",
                                    Double.class,
                                    row.get("id"))
                            / ((Number) row.get("capacity")).doubleValue();
            if (load < best) {
                chosen = row.get("id").toString();
                best = load;
            }
        }
        db.update(
                "insert into repair_order(id,claim_id,engineer_id,stage,created) values(?,?,?,?,?)",
                id(),
                cid,
                chosen,
                chosen == null ? "待调度" : "待接单",
                now);
    }

    /** 先确认新联系人仍获企业授权。已派工的维修改约后转为待协调，原安排不能直接当成已取消。 */
    public void amend(Claim claim, ClaimAction a) {
        check(
                a.contact() != null
                        && Set.of("远程", "上门").contains(Objects.toString(a.channel(), "")),
                "请选择联系人和服务方式");
        check(
                db.update(
                                "update service_profile set contact_id=?,channel=?,expected=? where case_id=? and exists(select 1 from customer_contact x join customer_account t on t.id=x.account_id join service_case s on t.company=s.company where s.id=? and x.authorized=true and x.id=?)",
                                a.contact(),
                                a.channel(),
                                a.expected(),
                                claim.caseId(),
                                claim.caseId(),
                                a.contact())
                        == 1,
                "联系人未授权");
        db.update(
                "update repair_order set stage='待协调' where claim_id=? and stage='已派工' and finished is null",
                claim.id());
        db.update(
                "update claim set revision=revision+1 where case_id=? and id<>?",
                claim.caseId(),
                claim.id());
    }

    /** 送审前锁定已验收的销售明细，从订单金额中扣除同设备其他未撤回、未拒绝的退款申请金额。 本次金额超过剩余可退金额时拒绝送审，防止重复退款。 */
    public void requestAmount(String cid, BigDecimal amount) {
        check(amount != null && amount.signum() > 0, "请填写正数退款金额");
        List<Map<String, Object>> items =
                db.queryForList(
                        """
 select i.device,i.amount from sales_item i join sales_order o on o.sale_no=i.sale_no join customer_account a on a.id=o.account_id
 join service_case s on s.device=i.device and s.company=a.company join claim c on c.case_id=s.id
 where c.id=? and i.accepted is not null for update
 """,
                        cid);
        check(!items.isEmpty(), "缺少已验收的销售明细，需人工核对");
        Map<String, Object> item = items.getFirst();
        BigDecimal used =
                db.queryForObject(
                        "select coalesce(sum(r.requested),0) from return_request r join claim c on c.id=r.claim_id join service_case s on c.case_id=s.id where s.device=? and c.kind='退款' and c.id<>? and c.state not in ('已拒绝','已撤回')",
                        BigDecimal.class,
                        item.get("device"),
                        cid);
        check(amount.add(used).compareTo((BigDecimal) item.get("amount")) <= 0, "超过订单可退余额");
        if (db.update("update return_request set requested=? where claim_id=?", amount, cid) == 0)
            db.update("insert into return_request(claim_id,requested) values(?,?)", cid, amount);
    }

    /** 分别保存每个岗位的审批意见。财务通过后才记下批准金额，到账情况另行登记。 */
    public void decide(String cid, String stage, Actor actor, ClaimAction action, long now) {
        db.update(
                "insert into refund_decision values(?,?,?,?,?,?)",
                cid,
                stage,
                actor.name(),
                action.action(),
                action.note(),
                now);
        if (stage.equals("财务") && action.action().equals("批准"))
            db.update("update return_request set approved=requested where claim_id=?", cid);
    }

    /** 根据办理动作记录维修、投诉、回访或退款结果，并生成站内通知。这些记录与申请状态一起保存或一起撤销。 */
    public void record(Claim claim, Actor actor, ClaimAction a, long now) {
        String cid = claim.id(), op = a.action();

        if (claim.kind().equals("维修")) repair(claim, a, now);
        if (op.equals("催办")
                && db.queryForObject(
                                "select count(*) from case_event e join claim c on e.claim_id=c.id where c.case_id=? and e.action='催办'",
                                Integer.class,
                                claim.caseId())
                        == 1)
            db.update(
                    "insert into job(id,claim_id,task,status,next_at,detail) values(?,?,'PRIORITY','WAITING',?,'重复催办，请主管跟进')",
                    id(),
                    cid,
                    now);
        if (Set.of("联系客户", "撤回", "办结", "拒绝", "登记到账", "确认").contains(op))
            db.update(
                    "update job set status='DONE' where claim_id=? and task='PRIORITY' and status='WAITING'",
                    cid);
        if (claim.kind().equals("投诉")) {
            if (op.equals("升级"))
                db.update(
                        "update complaint_detail set level_no=level_no+1,priority='高' where claim_id=?",
                        cid);
            db.update(
                    "insert into complaint_action select ?,claim_id,?,level_no,?,?,? from complaint_detail where claim_id=?",
                    id(),
                    op,
                    a.note(),
                    actor.name(),
                    now,
                    cid);
        }
        if (op.equals("回访")) {
            check(
                    a.rating() != null
                            && a.rating() >= 1
                            && a.rating() <= 5
                            && Set.of("已解决", "复发", "新问题")
                                    .contains(Objects.toString(a.feedback(), "")),
                    "需登记满意度与问题分类");
            db.update(
                    "insert into followup_result values(?,?,?,?,?,?)",
                    cid,
                    claim.revision() + 1,
                    a.rating(),
                    a.feedback(),
                    a.note(),
                    now);
        }
        if (op.equals("登记到账")) {
            check(
                    a.reference() != null
                            && a.reference().matches("[A-Za-z0-9_-]{4,80}")
                            && a.amount() != null,
                    "请核对财务流水与金额");
            check(
                    db.update(
                                    "insert into refund_transfer select claim_id,?,approved,'财务核验',?,? from return_request where claim_id=? and approved=?",
                                    a.reference(),
                                    actor.name(),
                                    now,
                                    cid,
                                    a.amount())
                            == 1,
                    "金额与批准结果不符");
        }
        if (op.equals("办结") && claim.kind().equals("换货")) {
            check(
                    a.reference() != null
                            && !a.reference().isBlank()
                            && a.reference().length() <= 64,
                    "请记录交接设备编号");
            check(
                    db.update(
                                    "update return_request set replacement=?,received=? where claim_id=?",
                                    a.reference(),
                                    now,
                                    cid)
                            == 1,
                    "缺少换货申请");
        }
        db.update("insert into service_notice values(?,?,?,?)", cid, claim.revision() + 1, op, now);
    }

    /** 重新打开维修申请时新建工单，原来的维修结论继续保留。改约后要重新派工才能办结。 */
    private void repair(Claim claim, ClaimAction a, long now) {
        String cid = claim.id();
        if (a.action().equals("重开")) {
            assign(
                    cid,
                    db.queryForObject(
                            "select company from service_case where id=?",
                            String.class,
                            claim.caseId()),
                    now);
            return;
        }
        List<String> ids =
                db.queryForList(
                        "select id from repair_order where claim_id=? and finished is null",
                        String.class,
                        cid);
        if (ids.isEmpty()) return;
        String work = ids.getFirst();
        switch (a.action()) {
            case "派工" -> {
                check(a.note().length() <= 120, "派工安排请控制在120字以内");
                db.update(
                        "update repair_order set stage='已派工',scheduled=? where id=?",
                        a.note(),
                        work);
            }
            case "撤回" ->
                    db.update(
                            "update repair_order set stage='已取消',finished=? where id=?", now, work);
            case "办结" -> {
                check(
                        db.update(
                                        "update repair_order set stage='已完工',finished=? where id=? and stage='已派工'",
                                        now,
                                        work)
                                == 1,
                        "请先完成派工或协调");
                db.update(
                        "insert into repair_result values(?,?,?,?,?,?)",
                        work,
                        a.note(),
                        a.parts(),
                        a.hours(),
                        a.fee(),
                        a.quoted());
            }
            default -> {
                /* 补充说明或催办不会改变原来的派工安排。 */
            }
        }
    }
}
