package com.aftersales.care.observability.logging;

import static com.aftersales.care.observability.tracing.TraceContext.trace;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 记录一次 HTTP 请求是否成功、用了多久，客户提交的内容不进入访问日志。 */
public final class RequestLog {
    /** 从当前请求中取出日志所需的信息，不另外保存用户账号。 */
    private RequestLog() {}

    private static final Logger LOG = LoggerFactory.getLogger(RequestLog.class);

    /** 访问日志只记录追踪号、请求方法、响应状态和耗时，不写入问题正文或密钥。 */
    public static void completed(String method, int status, long elapsedNanos) {
        LOG.info(
                "trace={} http={} status={} ms={}",
                trace(),
                method,
                status,
                elapsedNanos / 1000000);
    }
}
