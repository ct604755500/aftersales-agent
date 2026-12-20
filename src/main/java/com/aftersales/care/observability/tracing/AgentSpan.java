package com.aftersales.care.observability.tracing;

import static com.aftersales.care.domain.shared.Identifiers.id;
import static com.aftersales.care.observability.tracing.TraceContext.trace;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.*;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Scope;

/** 把一次操作的起止和结果记录到 OpenTelemetry，方便沿同一个追踪号排查问题。 只记录必要的编号和阶段名称，不采集用户问题、模型原文、密钥或附件。 */
public final class AgentSpan implements AutoCloseable {
    private final Span span;
    private final Scope scope;

    /** 开始追踪当前操作，记下运行编号和请求追踪号，方便关联业务记录和日志。 */
    public AgentSpan(String operation, String run) {
        span =
                GlobalOpenTelemetry.getTracer("com.aftersales.care")
                        .spanBuilder(operation)
                        .startSpan();
        span.setAttribute("care.run", run);
        span.setAttribute("care.trace", trace());
        scope = span.makeCurrent();
    }

    /** 已有有效的追踪号时沿用它。没有时生成新的编号，方便在本机查日志。 */
    public static String requestId() {
        SpanContext c = Span.current().getSpanContext();
        return c.isValid() ? c.getTraceId() : id();
    }

    /** 在当前追踪记录中标出执行到哪一步，只写预先定义的阶段名，不写客户输入。 */
    public static void stage(String name) {
        Span.current().addEvent(name);
    }

    /** 标记本次操作失败，不把可能包含敏感数据的异常详情发给追踪服务。 */
    public static void failure() {
        Span.current().setStatus(StatusCode.ERROR);
    }

    /** 恢复上一级操作的追踪环境，再结束当前操作的计时。 */
    @Override
    public void close() {
        try {
            scope.close();
        } finally {
            span.end();
        }
    }
}
