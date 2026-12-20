package com.aftersales.care.observability.tracing;

import java.util.Objects;
import org.slf4j.MDC;

/** 让同一次请求产生的日志和操作记录使用同一个追踪号。 */
public final class TraceContext {
    /** 追踪号跟随当前请求，不在不同请求之间共用。 */
    private TraceContext() {}

    /** 读取当前请求的追踪号。定时任务没有请求号时，用 scheduler 标记来源。 */
    public static String trace() {
        return Objects.toString(MDC.get("trace"), "scheduler");
    }
}
