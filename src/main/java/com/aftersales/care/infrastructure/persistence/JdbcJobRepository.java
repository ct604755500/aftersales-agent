package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.domain.shared.BusinessRules.check;
import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.workflow.execution.JobRepository;
import com.aftersales.care.workflow.execution.LeasedJob;
import com.aftersales.care.workflow.integration.ApprovalGateway;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 记录每个后台任务由哪一次领取负责处理。 任务被重新领取后，旧处理线程即使晚些拿到结果，也不能覆盖新一轮的进度。 */
@Repository
@RequiredArgsConstructor
public class JdbcJobRepository implements JobRepository {
    private final JdbcTemplate db;

    /** 为任务分配编号并排队等待执行。重试外部审批时沿用这个编号，方便对方识别重复请求。 */
    @Override
    public void enqueue(String claim, String task, long due) {
        db.update(
                "insert into job(id,claim_id,task,status,next_at) values(?,?,?,'READY',?)",
                id(),
                claim,
                task,
                due);
    }

    /** 结束尚未完成的回访任务。已完成或已取消的历史任务保持不变。 */
    @Override
    public void finishFollowup(String cid, String status) {
        db.update(
                "update job set status=? where claim_id=? and task='FOLLOW_UP' and status in ('READY','WAITING','LEASED')",
                status,
                cid);
    }

    /** 按下次处理时间从晚到早列出最多 250 条任务，供内部人员排查。 */
    @Override
    public List<Map<String, Object>> recent() {
        return db.queryForList("select * from job order by next_at desc limit 250");
    }

    /** 让已用完重试次数的任务重新排队。失败计数归零，仍跟踪原来的外部审批流程。 */
    @Override
    public boolean retry(String id) {
        return db.update(
                        "update job set status='READY',attempts=0,next_at=?,detail='人工重新对账' where id=? and status='DEAD'",
                        System.currentTimeMillis(),
                        id)
                == 1;
    }

    /** 分别检查是否逾期未接单、未联系客户或即将超过办理期限。同一截止时间的同一类提醒只发一次。 如果检查时剩余时间已不足两小时，只发较紧急的提醒，不再补发八小时提醒。 */
    @Override
    @org.springframework.transaction.annotation.Transactional
    public void warn(long now) {
        // 接单和联系客户各有自己的截止时间，不能根据整张单还剩多少时间来判断。
        for (boolean accept : new boolean[] {true, false}) {
            String field = accept ? "accept_by" : "contact_by",
                    flag = accept ? "accepted" : "contacted";
            String label = accept ? "未接单提醒" : "未联系客户提醒";
            List<Map<String, Object>> missing =
                    db.queryForList(
                            "select c.id,c.revision,x."
                                    + field
                                    + " as milestone from claim c join response_clock x on x.claim_id=c.id where c.state in ('待受理','处理中') and x.pause_at is null and not x."
                                    + flag
                                    + " and x."
                                    + field
                                    + "<=? and not exists (select 1 from sla_checkpoint p where p.claim_id=c.id and p.deadline=x."
                                    + field
                                    + " and p.stage=?) order by x."
                                    + field
                                    + " limit 50 for update",
                            now,
                            label);
            for (Map<String, Object> item : missing) {
                db.update(
                        "insert into sla_checkpoint values(?,?,?,?)",
                        item.get("id"),
                        item.get("milestone"),
                        label,
                        now);
                db.update(
                        "insert into service_notice values(?,?,?,?)",
                        item.get("id"),
                        item.get("revision"),
                        label,
                        now);
            }
        }
        long soon = now + 7200000L;
        List<Map<String, Object>> rows =
                db.queryForList(
                        """
        select id,revision,due_at from claim c where due_at>? and due_at<=?
        and not exists(select 1 from sla_checkpoint p where p.claim_id=c.id and p.deadline=c.due_at and p.stage=case when c.due_at<=? then '距截止不足两小时' else '距截止不足八小时' end)
        order by due_at limit 50 for update
        """,
                        now,
                        now + 28800000L,
                        soon);
        for (Map<String, Object> r : rows) {
            Object key = r.get("id");
            long deadline = ((Number) r.get("due_at")).longValue();
            String stage = deadline <= soon ? "距截止不足两小时" : "距截止不足八小时";
            db.update("insert into sla_checkpoint values(?,?,?,?)", key, deadline, stage, now);
            db.update(
                    "insert into service_notice values(?,?,?,?)",
                    key,
                    r.get("revision"),
                    stage,
                    now);
        }
    }

    /** 先选出最早到期的 50 项超时申请。真正升级前还要检查期限是否已变。 */
    @Override
    public List<String> overdue(long now) {
        return db.queryForList(
                "select id from claim where due_at<=? order by due_at limit 50", String.class, now);
    }

    /** 只有申请现在仍超时才转给主管。转交后清空本轮截止时间，防止下次检查再次升级。 */
    @Override
    public boolean escalate(String cid, long now) {
        return db.update(
                        "update claim set assignee='主管',revision=revision+1,updated=?,due_at=null where id=? and due_at<=?",
                        now,
                        cid,
                        now)
                == 1;
    }

    /** 记录一次已完成的超时升级任务，并在申请详情中留下对应通知。 */
    @Override
    public void recordSla(String cid, long now) {
        db.update(
                "insert into job(id,claim_id,task,status,next_at) values(?,?,?,'DONE',?)",
                id(),
                cid,
                "SLA",
                now);
        db.update(
                "insert into service_notice select id,revision,'超时升级',? from claim where id=?",
                now,
                cid);
    }

    /** 按到期先后选取最多 20 个任务。上次被领取但超时未完成的任务也可以重新领取。 */
    @Override
    public List<String> due(long now) {
        return db.queryForList(
                "select id from job where status in ('READY','LEASED','POLL') and next_at<=? order by next_at limit 20",
                String.class,
                now);
    }

    /** 尝试领取一个到期任务，把本次占用的截止时间记在 next_at。 读取任务时再次核对这个时间。如果其他线程已经取得任务，就返回空结果。 */
    @Override
    public Optional<LeasedJob> acquire(String id, long now, long lease) {
        if (db.update(
                        "update job set status='LEASED',next_at=? where id=? and status in ('READY','LEASED','POLL') and next_at<=?",
                        lease,
                        id,
                        now)
                != 1) return Optional.empty();
        return db
                .query(
                        "select claim_id,task,external_id,attempts from job where id=? and next_at=? and status='LEASED'",
                        (r, i) ->
                                new LeasedJob(
                                        id,
                                        r.getString(1),
                                        r.getString(2),
                                        r.getString(3),
                                        r.getInt(4),
                                        lease),
                        id,
                        lease)
                .stream()
                .findFirst();
    }

    /** 只有本次领取记录仍然有效，才能把回访任务改成等待人工处理。 */
    @Override
    public boolean waiting(LeasedJob job) {
        return db.update(
                        "update job set status='WAITING' where id=? and status='LEASED' and next_at=?",
                        job.id(),
                        job.lease())
                == 1;
    }

    /** 保存外部流程编号并清零连续失败次数。审批还没结束就安排下次查询，已有最终结果就结束任务。 */
    @Override
    public boolean complete(
            LeasedJob job, ApprovalGateway.Result result, long next, boolean pending) {
        return db.update(
                        "update job set status=?,next_at=?,external_id=?,attempts=0,detail=? where id=? and status='LEASED' and next_at=?",
                        pending ? "POLL" : "DONE",
                        next,
                        result.instanceId(),
                        result.status(),
                        job.id(),
                        job.lease())
                == 1;
    }

    /** 查出正在审批的申请类型。退款和投诉即使都获批准，接下来的处理也不同。 */
    @Override
    public String kind(String cid) {
        return db.queryForObject("select kind from claim where id=?", String.class, cid);
    }

    /** 仅在申请仍处于外部审批中时写入结果。状态已改变时撤销本次更新，避免覆盖最新进度。 */
    @Override
    public void review(String cid, String state, long now, Long due) {
        check(
                db.update(
                                "update claim set state=?,revision=revision+1,updated=?,due_at=? where id=? and state='外部审批中'",
                                state,
                                now,
                                due,
                                cid)
                        == 1,
                "审批状态不匹配");
        if ("待付款核对".equals(state))
            db.update("update return_request set approved=requested where claim_id=?", cid);
    }

    /** 记录失败次数、失败原因和下次尝试时间。如果任务已被重新领取，忽略上一次执行迟到的错误。 */
    @Override
    public void fail(LeasedJob job, String state, long next, String reason) {
        db.update(
                "update job set status=?,next_at=?,attempts=?,detail=? where id=? and status='LEASED' and next_at=?",
                state,
                next,
                job.attempts() + 1,
                reason,
                job.id(),
                job.lease());
    }
}
