package com.aftersales.care.application.observability;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.observability.tracing.RunTrace;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/** 查询本人最近的运行和各步骤耗时，同时提供工作台要显示的功能开关。 */
@Service
@RequiredArgsConstructor
public class RunQueryService {
    private final RunTrace records;
    private final Environment env;

    /** 查询本人最近的对话，供页面统计成功率和成功请求的耗时。 */
    public List<Map<String, Object>> runs(Actor actor) {
        return records.runs(actor);
    }

    /** 只允许查看本人发起的运行。知道别人的运行编号也查不到执行步骤。 */
    public List<Map<String, Object>> steps(Actor actor, String run) {
        return records.steps(actor, run);
    }

    /** 列出当前环境启用的功能。这里读取配置，不向记忆、知识库或审批服务发送探测请求。 */
    public Map<String, Boolean> status() {
        return Map.of(
                "local",
                env.getProperty("care.seed", Boolean.class, false),
                "openviking",
                env.getProperty("app.openviking.enabled", Boolean.class, false),
                "weknora",
                env.getProperty("app.policy-knowledge.enabled", Boolean.class, false),
                "external",
                !env.getProperty("care.workflow.url", "").isBlank());
    }
}
