package com.aftersales.care.api.security;

import static com.aftersales.care.observability.tracing.TraceContext.trace;

import com.aftersales.care.observability.logging.RequestLog;
import com.aftersales.care.observability.tracing.AgentSpan;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** 在业务接口执行前检查登录状态和请求头，在请求结束时记录状态、用时和追踪号。 */
@Component
public class SessionFilter extends OncePerRequestFilter {

    /** 为请求分配追踪号并检查登录状态。写入请求必须带 X-Care 请求头，登录接口之外的业务请求还需要有效会话。 */
    protected void doFilterInternal(HttpServletRequest r, HttpServletResponse s, FilterChain chain)
            throws IOException, ServletException {
        long start = System.nanoTime();
        try (MDC.MDCCloseable ignored = MDC.putCloseable("trace", AgentSpan.requestId())) {
            s.setHeader("X-Trace-Id", trace());
            s.setHeader("X-Content-Type-Options", "nosniff");
            s.setHeader(
                    "Content-Security-Policy",
                    "default-src 'self'; object-src 'none'; frame-ancestors 'none'; base-uri 'none'");
            s.setHeader("Cache-Control", "no-store");
            String path = r.getRequestURI();
            try {
                if (path.startsWith("/api/")) {
                    if (!r.getMethod().equals("GET") && !"1".equals(r.getHeader("X-Care"))) {
                        s.setStatus(403);
                        return;
                    }
                    if (!path.equals("/api/login")) {
                        HttpSession session = r.getSession(false);
                        if (session == null || session.getAttribute("actor") == null) {
                            s.setStatus(401);
                            return;
                        }
                    }
                }
                chain.doFilter(r, s);
            } finally {
                // 被拒绝的请求也要记录状态和耗时。异步对话的完整用时另见运行记录。
                if (path.startsWith("/api/"))
                    RequestLog.completed(r.getMethod(), s.getStatus(), System.nanoTime() - start);
            }
        }
    }
}
