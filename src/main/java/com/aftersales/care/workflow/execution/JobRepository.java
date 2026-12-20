package com.aftersales.care.workflow.execution;

import com.aftersales.care.workflow.integration.ApprovalGateway;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 管理后台任务从排队、领取到完成或重试的过程，防止同一个结果被处理两次。 */
public interface JobRepository {
    /** 检查未接单、未联系客户和即将超时的申请，同一项提醒只发一次。 */
    void warn(long now);

    /** 保存申请变更时一并创建后台任务，并指定最早可以开始处理的时间。 */
    void enqueue(String claim, String task, long due);

    /** 回访完成或申请重新打开时，关闭旧的回访待办。 */
    void finishFollowup(String cid, String status);

    /** 列出后台任务的状态和下次执行时间，供内部人员查看。 */
    List<Map<String, Object>> recent();

    /** 重新启用已经停止重试的任务，继续使用原编号查询外部审批结果。 */
    boolean retry(String id);

    /** 找出截至指定时刻已经超时的申请，交给调度器逐项核对。 */
    List<String> overdue(long now);

    /** 再次检查申请是否仍超时。只有成功转交主管才返回成功。 */
    boolean escalate(String cid, long now);

    /** 记录这次超时升级，方便日后核查处理时间和对应申请。 */
    void recordSla(String cid, long now);

    /** 查找已到执行时间或上次领取后超时的任务。拿到候选编号后，还需要单独领取。 */
    List<String> due(long now);

    /** 尝试领取指定任务。别人已经领取时返回空结果，领取成功后要凭这次的截止时间提交处理结果。 */
    Optional<LeasedJob> acquire(String id, long now, long lease);

    /** 将回访任务交给工作人员处理。如果任务已被其他线程重新领取，返回失败。 */
    boolean waiting(LeasedJob job);

    /** 保存企业审批编号和处理进度。保存失败时不能继续修改申请，审批未完成时安排下次查询。 */
    boolean complete(LeasedJob job, ApprovalGateway.Result result, long next, boolean pending);

    /** 读取本地申请类型，决定外部批准后该进入哪一步。 */
    String kind(String cid);

    /** 只给仍在等待外部审批的申请更新结果，并设置下一步的截止时间。 */
    void review(String cid, String state, long now, Long due);

    /** 记录本次失败和下次重试时间，或标记为停止重试。忽略已被替换的执行线程提交的结果。 */
    void fail(LeasedJob job, String state, long next, String reason);
}
