package com.aftersales.care.api.workflow;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.workflow.execution.WorkflowWorker;
import com.aftersales.care.workflow.recovery.JobRecovery;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 查看后台任务，或让停止重试的任务继续核对原流程。不能直接改写审批结果。 */
@RestController
@RequestMapping("/api/jobs")
@RequiredArgsConstructor
public class WorkflowController {
    private final WorkflowWorker worker;
    private final JobRecovery recovery;

    /** 供内部人员查看任务目前的状态、已经尝试的次数和上次失败原因。 */
    @GetMapping
    public List<Map<String, Object>> jobs(@SessionAttribute Actor actor) {
        return worker.recent(actor);
    }

    /** 主管可以恢复已停止重试的任务。继续使用原来的业务编号，避免重复发起审批。 */
    @PostMapping("/{id}/retry")
    public void retry(@SessionAttribute Actor actor, @PathVariable String id) {
        recovery.retry(actor, id);
    }
}
