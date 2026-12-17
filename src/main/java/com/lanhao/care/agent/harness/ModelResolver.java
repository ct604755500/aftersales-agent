package com.lanhao.care.agent.harness;

import static com.lanhao.care.domain.shared.BusinessRules.check;

import com.lanhao.care.agent.hook.MeteredModel;
import com.lanhao.care.application.model.CredentialCipher;
import com.lanhao.care.application.model.ModelRepository;
import com.lanhao.care.application.model.ModelSettings;
import com.lanhao.care.domain.identity.Actor;
import com.lanhao.care.observability.metrics.RuntimeMetrics;
import com.lanhao.care.observability.metrics.UsageLedger;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.extensions.model.dashscope.DashScopeChatModel;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import java.math.BigDecimal;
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
    private final com.lanhao.care.application.model.CostSettings costs;

    /** 选择系统模型时读取部署配置。使用个人模型时，先检查模型和密钥是否属于当前用户，再核对供应商和有效期。 */
    public Model resolve(Actor a, String run, String profile, String ref) {
        if ("system".equals(profile)) {
            String key = env.getProperty("app.agent.api-key", "");
            check(!key.isBlank(), "系统模型未配置");
            var b =
                    DashScopeChatModel.builder()
                            .modelName(
                                    env.getRequiredProperty("app.agent.model-name")
                                            .replaceFirst("^dashscope:", ""))
                            .apiKey(key)
                            .stream(false)
                            .enableThinking(false)
                            .defaultOptions(
                                    GenerateOptions.builder()
                                            .temperature(
                                                    env.getProperty(
                                                            "app.agent.temperature",
                                                            Double.class,
                                                            0.1))
                                            .maxTokens(
                                                    env.getProperty(
                                                            "app.agent.max-tokens",
                                                            Integer.class,
                                                            1500))
                                            .build());
            String base = env.getProperty("app.agent.base-url", "");
            if (!base.isBlank()) b.baseUrl(base);
            return new MeteredModel(
                    repository,
                    ledger,
                    metrics,
                    b.build(),
                    a.name(),
                    run,
                    profile,
                    "system",
                    costs.price("input"),
                    costs.price("output"),
                    Long.MAX_VALUE);
        }
        var p = repository.authorized(a, profile, ref);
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
                        .stream(false)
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
}
