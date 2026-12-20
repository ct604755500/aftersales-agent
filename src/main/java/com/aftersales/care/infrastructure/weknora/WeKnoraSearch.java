package com.aftersales.care.infrastructure.weknora;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.infrastructure.http.ContextClientFactory;
import com.aftersales.care.memory.retrieval.KnowledgeSearch;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** 从部署时指定的 WeKnora 知识库搜索参考资料。售后流程按诉求查政策，知识问答助手可以直接按问题搜索。 */
@Component
@RequiredArgsConstructor
public class WeKnoraSearch implements KnowledgeSearch {
    private final ContextClientFactory clients;
    private final Environment env;

    /** 检查配置是否允许检索。没有设置时默认关闭。 */
    boolean enabled(String prefix) {
        return env.getProperty("app." + prefix + ".enabled", Boolean.class, false);
    }

    /** 排除相关性分数过低的结果，每条保留文档编号和前 600 个字符。没有符合要求的资料时明确提示依据不足。 */
    public String policy(String query) {
        if (!enabled("policy-knowledge")) return "知识库未连接";
        String p = "app.policy-knowledge.";
        JsonNode r =
                clients.client("policy-knowledge")
                        .post()
                        .uri("/knowledge-search")
                        .body(
                                Map.of(
                                        "query",
                                        query,
                                        "knowledge_base_ids",
                                        List.of(env.getRequiredProperty(p + "knowledge-base-id"))))
                        .retrieve()
                        .body(JsonNode.class);
        check(r != null && r.path("success").asBoolean(), "知识库暂不可用");
        List<String> evidence = new ArrayList<>();
        for (JsonNode hit : r.path("data")) {
            if (hit.path("score").asDouble() < env.getProperty(p + "min-score", Double.class, 0.6))
                continue;
            evidence.add(
                    hit.path("knowledge_id").asText()
                            + " "
                            + limit(hit.path("content").asText(), 600));
            if (evidence.size() >= env.getProperty(p + "top-k", Integer.class, 3)) break;
        }
        return evidence.isEmpty() ? "没有有效依据" : String.join("\n", evidence);
    }

    /** 只保留指定长度以内的文字，给用户问题和其他资料留出空间。 */
    static String limit(String text, int length) {
        return text.substring(0, Math.min(length, text.length()));
    }
}
