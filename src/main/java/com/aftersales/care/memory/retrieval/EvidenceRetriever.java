package com.aftersales.care.memory.retrieval;

import com.aftersales.care.memory.longterm.LongTermMemory;
import com.aftersales.care.observability.tracing.RunTrace;
import com.aftersales.care.ontology.mapping.IntentVocabulary;
import com.aftersales.care.ontology.model.IntentPlan;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/** 售后助手需要参考资料时，向知识库查政策，向长期记忆服务查同一台设备的历史。 */
@Service
@RequiredArgsConstructor
public class EvidenceRetriever {
    private final LongTermMemory memory;
    private final KnowledgeSearch knowledge;
    private final RunTrace records;
    private final Environment env;
    private final IntentVocabulary vocabulary;

    /** 用识别出的业务诉求查找设备历史和相关政策。外部查询失败时告诉助手资料不足，不能据此承诺保修或退款。 */
    public String retrieve(String run, String device, IntentPlan plan) {
        long before;
        StringBuilder context = new StringBuilder();
        String query = String.join(" ", plan.intents());
        if (env.getProperty("app.policy-knowledge.enabled", Boolean.class, false)) {
            appendPolicies(context, run, vocabulary.policyQueries(plan.intents()));
        }
        if (!device.isBlank()
                && env.getProperty("app.openviking.enabled", Boolean.class, false)
                && !plan.intents().equals(Set.of("进度"))) {
            before = System.currentTimeMillis();
            try {
                Map<String, String> memory = this.memory.recall(device, query);
                context.append("\n历史参考 ").append(memory);
                records.step(run, "OpenViking", memory.keySet().toString(), before);
            } catch (RuntimeException e) {
                records.step(run, "OpenViking", "降级", before);
            }
        }
        return context.toString();
    }

    /** 每类政策只查询一次。用虚拟线程并行等待有限的词表查询，按固定顺序记录结果。单项超时不丢弃其他依据，也不会自动重试。 */
    private void appendPolicies(StringBuilder context, String run, Map<String, String> queries) {
        if (queries.isEmpty()) return;
        long before = System.currentTimeMillis();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Map<String, CompletableFuture<String>> pending = new LinkedHashMap<>();
            queries.forEach(
                    (kind, question) ->
                            pending.put(
                                    kind,
                                    CompletableFuture.supplyAsync(
                                            () -> knowledge.policy(question), executor)));
            pending.forEach(
                    (kind, future) -> {
                        context.append("\n系统检索的知识库资料（非客户提供） ").append(kind).append(" ");
                        try {
                            String result = future.join();
                            context.append(result);
                            records.step(run, "WeKnora", kind + " 已检索", before);
                        } catch (java.util.concurrent.CompletionException failure) {
                            records.step(run, "WeKnora", kind + " 降级", before);
                            context.append("知识库不可用，不得推断具体条款。");
                        }
                    });
        }
    }
}
