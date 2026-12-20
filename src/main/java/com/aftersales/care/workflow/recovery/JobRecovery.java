package com.aftersales.care.workflow.recovery;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.observability.metrics.RuntimeMetrics;
import com.aftersales.care.workflow.execution.JobRepository;
import com.aftersales.care.workflow.execution.LeasedJob;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 查不到审批结果时，先等一段时间再用原任务编号查询。连续失败达到上限后交给主管处理。 */
@Service
@RequiredArgsConstructor
public class JobRecovery {
    private final JobRepository repository;
    private final RuntimeMetrics metrics;

    /** 连续失败时逐次延长重试间隔，第五次失败后停止自动重试。只记录异常类型，遇到线程中断时保留中断标志。 */
    public void fail(LeasedJob job, Exception ex) {
        int attempt = job.attempts() + 1;
        long delay = Duration.ofSeconds(30).toMillis() << Math.min(5, attempt);
        repository.fail(
                job,
                attempt >= 5 ? "DEAD" : "READY",
                System.currentTimeMillis() + delay,
                "对账失败 " + ex.getClass().getSimpleName());
        metrics.jobFailure(job.task());
        if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
    }

    /** 主管核对原因后可以重新启动原任务，继续追踪之前的审批，避免重复提交。 */
    public void retry(Actor actor, String id) {
        actor.requireAdmin();
        check(repository.retry(id), "任务不可重试");
    }
}
