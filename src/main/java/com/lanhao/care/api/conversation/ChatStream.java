package com.lanhao.care.api.conversation;

import static com.lanhao.care.observability.tracing.TraceContext.trace;

import com.lanhao.care.application.conversation.ChatRequest;
import com.lanhao.care.application.conversation.ConversationService;
import com.lanhao.care.domain.identity.Actor;
import io.opentelemetry.context.Context;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 逐步向页面发送对话进度。即使页面断开，服务端仍会继续处理，用户可稍后从历史记录查看结果。 */
@Component
@RequiredArgsConstructor
public class ChatStream {
    private final ConversationService service;

    /** 在单独的虚拟线程中处理提问，沿用登录身份和请求追踪号。先发送进度，最后发送答复或失败提示。 */
    public SseEmitter open(Actor actor, ChatRequest request) {
        SseEmitter emitter = new SseEmitter(150000L);
        String traceId = trace();
        Context parent = Context.current();
        var available = new AtomicBoolean(true);
        emitter.onCompletion(() -> available.set(false));
        emitter.onTimeout(() -> available.set(false));
        Thread.startVirtualThread(
                () -> {
                    try (var scope = parent.makeCurrent();
                            var ignored = MDC.putCloseable("trace", traceId)) {
                        try {
                            var response =
                                    service.chat(
                                            actor,
                                            request,
                                            stage ->
                                                    send(
                                                            emitter,
                                                            available,
                                                            "progress",
                                                            Map.of("message", stage)));
                            send(emitter, available, "result", response);
                        } catch (IllegalArgumentException ex) {
                            send(
                                    emitter,
                                    available,
                                    "failure",
                                    Map.of("message", ex.getMessage(), "trace", traceId));
                        } catch (Exception ex) {
                            send(
                                    emitter,
                                    available,
                                    "failure",
                                    Map.of("message", "执行失败，请核对运行记录", "trace", traceId));
                        } finally {
                            if (available.get()) emitter.complete();
                        }
                    }
                });
        return emitter;
    }

    /** 连接断开后停止推送，避免一次发送失败打断服务端保存答复。 */
    private void send(SseEmitter emitter, AtomicBoolean available, String event, Object value) {
        if (!available.get()) return;
        try {
            emitter.send(SseEmitter.event().name(event).data(value));
        } catch (IOException | IllegalStateException closed) {
            available.set(false);
        }
    }
}
