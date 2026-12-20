package com.aftersales.care.observability.tracing;

import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Map;

/** 保存助手每一步做了什么、用了多久，便于用户按运行编号回查。 */
public interface RunTrace {
    /** 保存这轮对话中每项诉求和核对结果。再次打开历史会话时，可以分别查看和办理。 */
    void plan(String run, com.aftersales.care.ontology.model.IntentPlan plan);

    /** 列出当前用户最近几次提问的处理情况。 */
    List<Map<String, Object>> runs(Actor actor);

    /** 确认这次运行属于当前用户后，按发生顺序返回各步骤。 */
    List<Map<String, Object>> steps(Actor actor, String run);

    /** 记录某一步的处理结果和从指定时刻开始计算的耗时。结果中不得包含密钥。 */
    void step(String run, String stage, String outcome, long start);
}
