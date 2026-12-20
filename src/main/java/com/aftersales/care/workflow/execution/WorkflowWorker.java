package com.aftersales.care.workflow.execution;

import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.observability.tracing.AgentSpan;
import com.aftersales.care.workflow.integration.ApprovalGateway;
import com.aftersales.care.workflow.node.WorkflowUpdates;
import com.aftersales.care.workflow.recovery.JobRecovery;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** 定期检查未及时处理的申请，领取到期任务，安排回访或查询企业审批结果。 */
@Service
@RequiredArgsConstructor
public class WorkflowWorker {
    private final JobRepository jobs;
    private final WorkflowUpdates updates;
    private final JobRecovery recovery;
    private final ApprovalGateway gateway;

    /** 确认用户是内部人员后，列出后台任务、失败原因和下次重试时间。 */
    public List<Map<String, Object>> recent(Actor actor) {
        actor.requireStaff();
        return jobs.recent();
    }

    /** 定期检查提醒和超时申请，再逐个领取到期任务。每次领取可占用任务 90 秒，线程被中断时停止领取。 */
    @Scheduled(fixedDelayString = "${care.job-delay}")
    public void tick() {
        long now = System.currentTimeMillis();
        jobs.warn(now);
        for (String claim : jobs.overdue(now)) updates.escalate(claim, now);
        for (String id : jobs.due(now)) {
            if (Thread.currentThread().isInterrupted()) break;
            long requested = System.currentTimeMillis();
            jobs.acquire(id, requested, requested + 90000).ifPresent(this::execute);
        }
    }

    /** 回访任务转给工作人员。审批任务先向企业系统查询结果，再开启数据库事务保存进度，避免等待网络时一直锁住申请。 */
    private void execute(LeasedJob job) {
        try (AgentSpan span = new AgentSpan("care.workflow.node", job.id())) {
            if (job.task().equals("FOLLOW_UP")) {
                updates.followup(job);
                return;
            }
            ApprovalGateway.Result result =
                    gateway.sync(job.id(), job.claimId(), job.task(), job.externalId() != null);
            updates.reconcile(job, result, System.currentTimeMillis());
        } catch (Exception error) {
            recovery.fail(job, error);
        }
    }
}
