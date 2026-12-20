package com.aftersales.care.workflow.node;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.application.aftersales.ServiceDeadlines;
import com.aftersales.care.domain.complaint.Claim;
import com.aftersales.care.observability.audit.CaseAudit;
import com.aftersales.care.workflow.execution.JobRepository;
import com.aftersales.care.workflow.execution.LeasedJob;
import com.aftersales.care.workflow.integration.ApprovalGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 保存审批和回访结果前，先检查任务是否仍归本次执行处理，避免旧响应覆盖新进度。 */
@Service
@RequiredArgsConstructor
public class WorkflowUpdates {
    private final JobRepository jobs;
    private final CaseAudit audit;
    private final ServiceDeadlines deadlines;

    /** 转交主管前重新检查办理期限。只有确实发生了升级，才写入时间线和任务记录。 */
    @Transactional
    public void escalate(String cid, long now) {
        if (jobs.escalate(cid, now)) {
            audit.event(cid, "超时升级", "system", "已转主管跟进");
            jobs.recordSla(cid, now);
        }
    }

    /** 回访任务成功转为等待人工处理后，才在申请中记录回访待办。 */
    @Transactional
    public void followup(LeasedJob job) {
        if (jobs.waiting(job)) audit.event(job.claimId(), "回访待办", "system", "等待客户回访结果");
    }

    /** 先核对外部流程编号。如果还在审批就安排下次查询，有最终结果时才一起更新申请和操作记录。 外部批准退款只表示进入核款阶段，还需要财务确认到账。 */
    @Transactional
    public void reconcile(LeasedJob job, ApprovalGateway.Result result, long now) {
        check(
                job.externalId() == null || job.externalId().equals(result.instanceId()),
                "审批实例变化，请人工核对");
        boolean pending = result.status().equals("PENDING");
        // 任务可能已由其他线程接手。旧请求即使收到了审批结果，也不能再修改申请。
        if (!jobs.complete(job, result, now + 60000, pending) || pending) return;
        boolean pass = result.status().equals("APPROVED");
        String cid = job.claimId();
        jobs.review(
                cid,
                pass ? Claim.approved(jobs.kind(cid)) : "已拒绝",
                now,
                pass ? deadlines.due(now) : null);
        audit.event(cid, pass ? "外部批准" : "外部拒绝", "workflow", result.instanceId());
    }
}
