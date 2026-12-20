package com.aftersales.care.application.complaint;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.application.aftersales.ServiceDeadlines;
import com.aftersales.care.application.aftersales.ServiceEvidenceRepository;
import com.aftersales.care.domain.aftersales.ResponsePolicy;
import com.aftersales.care.domain.complaint.Claim;
import com.aftersales.care.domain.complaint.ClaimTransition;
import com.aftersales.care.domain.complaint.TransitionFacts;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.observability.audit.CaseAudit;
import com.aftersales.care.workflow.definition.WorkflowPolicy;
import com.aftersales.care.workflow.execution.JobRepository;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 同一服务单上的每项诉求单独办理。例如客户撤回退款后，维修申请仍可继续。 */
@Service
@RequiredArgsConstructor
public class ClaimService {
    private final ClaimRepository repository;
    private final CaseAudit audit;
    private final RefundService refunds;
    private final com.aftersales.care.application.aftersales.FulfilmentStore fulfilment;
    private final ServiceDeadlines deadlines;
    private final WorkflowPolicy policy;
    private final JobRepository jobs;
    private final ServiceEvidenceRepository evidence;

    /** 列出当前用户能查看的各项申请和进度。 */
    public List<ClaimView> list(Actor actor) {
        return repository.list(actor);
    }

    /** 按申请编号查看办理过程，使用与申请列表相同的权限限制。 */
    public List<EventView> history(Actor actor, String id) {
        return repository.history(actor, id);
    }

    /** 办理一项申请。先检查用户权限和页面版本，再按当前状态决定能否执行。 状态、审批意见、后续任务和操作记录一起保存，其中任何一步失败都撤销本次修改。 */
    @Transactional
    public void act(Actor actor, String cid, ClaimAction command) {
        Claim claim =
                repository
                        .lock(actor, cid)
                        .orElseThrow(() -> new IllegalArgumentException("找不到申请"));
        check(command.revision() == claim.revision(), "申请已变更，请刷新核对");
        String op = command.action();
        long now = System.currentTimeMillis();
        String requester =
                Set.of("批准", "拒绝").contains(op) && "待审批".equals(claim.state())
                        ? repository.reviewRequester(cid)
                        : null;
        boolean refund = "退款".equals(claim.kind());
        boolean review = refund && Set.of("批准", "拒绝").contains(op);
        if (java.util.Set.of("technical", "commercial", "finance").contains(actor.role()))
            check(review || op.equals("登记到账"), "该岗位仅处理对应退款节点");
        ResponsePolicy rule = deadlines.current();
        long deadline =
                rule.deadline(
                        now, fulfilment.responseHours(claim.caseId()).orElse(rule.defaultHours()));
        ClaimTransition change =
                review
                        ? refunds.review(actor, claim, command, requester, deadline, now)
                        : ClaimTransition.decide(
                                claim,
                                actor,
                                op,
                                command.note(),
                                new TransitionFacts(
                                        deadline,
                                        policy.external(),
                                        "催办".equals(op)
                                                && repository.remindedSince(
                                                        cid, now - Duration.ofHours(1).toMillis()),
                                        requester,
                                        "重开".equals(op) && repository.hasOtherOpenClaim(claim)));
        if (refund && op.equals("送审")) refunds.submit(actor, claim, command);
        if (op.equals("变更安排")) fulfilment.amend(claim, command);
        Long adjusted = deadlines.track(cid, op, now, change.due(), rule);
        change = new ClaimTransition(change.state(), change.owner(), adjusted);
        fulfilment.record(claim, actor, command, now);
        repository.update(claim, change, now);
        // 先把待办和申请一起保存成功，后台任务才能发起外部审批。
        switch (op) {
            case "升级", "送审" -> {
                if (policy.external()) jobs.enqueue(cid, policy.process(claim.kind()), now);
            }
            case "确认" -> {
                jobs.enqueue(cid, "FOLLOW_UP", deadlines.followUp(now));
                evidence.queueReview(cid, claim.revision() + 1, now);
            }
            case "回访", "重开" -> {
                jobs.finishFollowup(cid, "回访".equals(op) ? "DONE" : "CANCELLED");
                if ("重开".equals(op)) evidence.cancelReview(cid, now);
            }
            default -> {
                /* 其他操作只更新本次办理记录，无需安排后续任务。 */
            }
        }
        audit.event(cid, op, actor.name(), command.note());
    }
}
