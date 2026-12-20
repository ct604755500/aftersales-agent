package com.aftersales.care.agent.harness;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.agent.hook.MeteredModel;
import com.aftersales.care.application.model.CostSettings;
import com.aftersales.care.application.model.CredentialCipher;
import com.aftersales.care.application.model.ModelRepository;
import com.aftersales.care.application.model.ModelSettings;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.observability.metrics.RuntimeMetrics;
import com.aftersales.care.observability.metrics.UsageLedger;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.extensions.model.dashscope.DashScopeChatModel;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import java.math.BigDecimal;
import java.net.URI;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/** 根据用户选择的模型找到对应的服务地址和密钥，防止把密钥发给其他供应商。 */
@Service
@RequiredArgsConstructor
public class ModelResolver {
    private final ModelRepository repository;
    private final ModelSettings settings;
    private final Environment env;
    private final CredentialCipher cipher;
    private final UsageLedger ledger;
    private final RuntimeMetrics metrics;
    private final CostSettings costs;
    private Model sharedSystemModel;
    private Model streamingSystemModel;

    /** 为本轮提问选定模型并绑定用户与运行编号，用于记录每次推理的用量。个人模型需要先通过归属、有效期和供应商检查。 */
    public Model resolve(Actor a, String run, String profile, String ref) {
        return resolve(a, run, profile, ref, false);
    }

    /** 网页实时回答使用流式客户端，完整返回及后台评测使用普通客户端。每轮计量包装始终独立。 */
    public Model resolve(Actor a, String run, String profile, String ref, boolean streaming) {
        if ("system".equals(profile)) {
            return new MeteredModel(
                    repository,
                    ledger,
                    metrics,
                    systemModel(streaming),
                    a.name(),
                    run,
                    profile,
                    "system",
                    costs.price("input"),
                    costs.price("output"),
                    Long.MAX_VALUE);
        }
        Map<String, Object> p = repository.authorized(a, profile, ref);
        String host = p.get("host").toString();
        check(settings.hosts().contains(host), "模型供应商已禁用");
        String base =
                "https://"
                        + host
                        + (host.equals("dashscope.aliyuncs.com") ? "/compatible-mode/v1" : "/v1");
        // 从服务端配置中取出允许访问的地址，忽略对话中提供的网址。
        base = env.getProperty("care.endpoints." + host, base);
        check(
                base.startsWith("https://") || base.startsWith("http://127.0.0.1:"),
                "模型连接必须使用 HTTPS");
        Model model =
                OpenAIChatModel.builder()
                        .modelName(p.get("model").toString())
                        .baseUrl(base)
                        .apiKey(
                                cipher.decrypt(
                                        a.name() + ref + host, p.get("ciphertext").toString()))
                        .stream(streaming)
                        .build();
        return new MeteredModel(
                repository,
                ledger,
                metrics,
                model,
                a.name(),
                run,
                profile,
                ref,
                (BigDecimal) p.get("price_in"),
                (BigDecimal) p.get("price_out"),
                (long) p.get("quota"));
    }

    /** 系统模型首次使用时读取部署配置，重启后应用新配置。只复用供应商客户端，每轮的计量和用户信息分别绑定。 */
    private synchronized Model systemModel(boolean streaming) {
        Model cached = streaming ? streamingSystemModel : sharedSystemModel;
        if (cached != null) return cached;
        Model client;
        String key = env.getProperty("app.agent.api-key", "");
        check(!key.isBlank(), "系统模型未配置");
        String name =
                env.getRequiredProperty("app.agent.model-name")
                        .replaceFirst("^dashscope:", "")
                        .strip();
        check(!name.isEmpty(), "系统模型名称为空");
        String base = env.getProperty("app.agent.base-url", "").strip().replaceFirst("/+$", "");
        String protocol = env.getProperty("app.agent.protocol", "auto");
        if (!base.isBlank()) validateEndpoint(base);
        if ("auto".equals(protocol))
            protocol = base.endsWith("/v1") && !base.endsWith("/api/v1") ? "openai" : "dashscope";
        GenerateOptions.Builder generation =
                GenerateOptions.builder()
                        .temperature(env.getProperty("app.agent.temperature", Double.class, 0.1))
                        .maxTokens(env.getProperty("app.agent.max-tokens", Integer.class, 4096));
        // 百炼的 DeepSeek V4 默认可能把大部分输出预算用于推理。只给这个兼容端点发送厂商扩展参数。
        if ("openai".equals(protocol)
                && base.endsWith("/compatible-mode/v1")
                && name.startsWith("deepseek-v4")) {
            generation.additionalBodyParam(
                    "enable_thinking",
                    env.getProperty("app.agent.dashscope-thinking", Boolean.class, true));
        }
        GenerateOptions options = generation.build();
        if ("openai".equals(protocol)) {
            check(!base.isBlank(), "兼容协议必须配置系统模型地址");
            client =
                    OpenAIChatModel.builder().modelName(name).baseUrl(base).apiKey(key).stream(
                                    streaming)
                            .generateOptions(options)
                            .build();
        } else {
            check("dashscope".equals(protocol), "不支持的系统模型协议");
            DashScopeChatModel.Builder builder =
                    DashScopeChatModel.builder().modelName(name).apiKey(key).stream(streaming)
                            .enableThinking(false)
                            .defaultOptions(options);
            if (!base.isBlank()) builder.baseUrl(base.replaceFirst("/api/v1$", ""));
            client = builder.build();
        }
        if (streaming) streamingSystemModel = client;
        else sharedSystemModel = client;
        return client;
    }

    /** 部署指定的地址只允许 HTTPS 或本机测试端口，禁止在地址中携带凭据、查询参数或片段。 */
    private void validateEndpoint(String base) {
        URI endpoint;
        try {
            endpoint = URI.create(base);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("系统模型地址格式无效");
        }
        check(
                endpoint.getHost() != null
                        && endpoint.getUserInfo() == null
                        && endpoint.getQuery() == null
                        && endpoint.getFragment() == null
                        && ("https".equals(endpoint.getScheme())
                                || "http".equals(endpoint.getScheme())
                                        && "127.0.0.1".equals(endpoint.getHost())
                                        && endpoint.getPort() > 0),
                "系统模型地址须使用 HTTPS 或本机测试端口");
    }
}
