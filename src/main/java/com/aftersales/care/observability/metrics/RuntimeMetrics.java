package com.aftersales.care.observability.metrics;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 统计后台任务失败次数、模型调用结果和对话耗时，方便判断慢在哪个环节。 */
@Component
@RequiredArgsConstructor
public class RuntimeMetrics {
    private final MeterRegistry registry;

    /** 按任务类型统计失败次数。不要给每个任务编号单独建一组指标，否则指标数量会不断增长。 */
    public void jobFailure(String task) {
        registry.counter("care.job.failure", "task", task).increment();
    }

    /** 按成功、失败、取消等结果统计模型请求。助手查完资料再请模型回答时，另算一次请求。 */
    public void modelCall(String status) {
        registry.counter("care.model.calls", "status", status).increment();
    }

    /** 记录成功回答一次问题用了多久，分别统计规则模式和模型模式。 */
    public void chat(boolean local, long duration) {
        registry.timer("care.chat", "mode", local ? "rules" : "model")
                .record(duration, java.util.concurrent.TimeUnit.MILLISECONDS);
    }
}
