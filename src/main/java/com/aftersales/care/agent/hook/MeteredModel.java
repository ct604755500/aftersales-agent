package com.aftersales.care.agent.hook;

import static com.aftersales.care.domain.shared.BusinessRules.check;
import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.application.model.ModelRepository;
import com.aftersales.care.observability.metrics.RuntimeMetrics;
import com.aftersales.care.observability.metrics.TokenUsage;
import com.aftersales.care.observability.metrics.UsageLedger;
import io.agentscope.core.message.Msg;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.ChatUsage;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.core.model.ToolSchema;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SignalType;

/** 记录每次模型调用的用量。一次提问中，助手查完资料再请模型回答，会产生另一笔调用记录。 */
@RequiredArgsConstructor
public final class MeteredModel implements Model {
    private final ModelRepository repository;
    private final UsageLedger ledger;
    private final RuntimeMetrics metrics;
    private final Model model;
    private final String owner, run, profile, ref;
    private final BigDecimal in, out;
    private final long quota;

    /** 返回实际调用的模型名称，便于 SDK 识别模型。 */
    public String getModelName() {
        return model.getModelName();
    }

    /** 告诉 SDK 这个模型一次最多能处理多少个 Token。 */
    public int getContextWindowSize() {
        return model.getContextWindowSize();
    }

    /**
     * 开始接收模型响应时才检查个人密钥和剩余额度，并创建本次调用记录。
     * 模型可能多次返回累计用量，只取最后一次，避免重复计费。没有收到用量时保留为未知。模型因长度上限停止时，先收齐末尾用量，再让本轮失败，避免把半句写入成功历史。
     *
     * @return 按原顺序发送模型回复的响应流
     */
    public Flux<ChatResponse> stream(
            List<Msg> messages, List<ToolSchema> tools, GenerateOptions options) {
        return Flux.defer(
                () -> {
                    long start = System.currentTimeMillis();
                    if (!"system".equals(profile)) {
                        check(repository.active(ref), "凭据已停用");
                        check(ledger.consumed(profile) < quota, "配置累计额度已耗尽");
                    }
                    String request = id();
                    ledger.begin(request, run, owner, profile, ref, start);
                    AtomicReference<ChatUsage> last = new AtomicReference<>();
                    AtomicBoolean truncated = new AtomicBoolean();
                    return Flux.defer(() -> model.stream(messages, tools, options))
                            .doOnNext(
                                    r -> {
                                        if (r.getUsage() != null) last.set(r.getUsage());
                                        if ("length".equalsIgnoreCase(r.getFinishReason()))
                                            truncated.set(true);
                                    })
                            .concatWith(
                                    Flux.defer(
                                            () ->
                                                    truncated.get()
                                                            ? Flux.error(
                                                                    new IllegalStateException(
                                                                            "模型输出达到长度上限，未生成完整答复"))
                                                            : Flux.empty()))
                            .doFinally(
                                    signal -> {
                                        ChatUsage u = last.get();
                                        TokenUsage usage =
                                                u == null
                                                        ? null
                                                        : new TokenUsage(
                                                                u.getInputTokens(),
                                                                u.getOutputTokens(),
                                                                u.getCachedTokens(),
                                                                u.getReasoningTokens());
                                        String status =
                                                signal == SignalType.ON_COMPLETE
                                                        ? (u == null ? "UNKNOWN" : "OK")
                                                        : signal == SignalType.CANCEL
                                                                ? "CANCELLED"
                                                                : "FAILED";
                                        ledger.finish(
                                                request,
                                                status,
                                                usage,
                                                usage == null ? null : usage.estimate(in, out),
                                                start);
                                        metrics.modelCall(status);
                                    });
                });
    }
}
