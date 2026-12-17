package com.lanhao.care.memory.retrieval;

import com.lanhao.care.memory.longterm.LongTermMemory;
import com.lanhao.care.observability.tracing.RunTrace;
import com.lanhao.care.ontology.mapping.IntentVocabulary;
import com.lanhao.care.ontology.model.IntentPlan;
import java.util.Set;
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
        if (env.getProperty("app.policy-knowledge.enabled", Boolean.class, false)
                && vocabulary.needsPolicy(plan.intents())) {
            before = System.currentTimeMillis();
            try {
                context.append("\n政策证据 ").append(knowledge.policy(query));
                records.step(run, "WeKnora", "已检索", before);
            } catch (RuntimeException e) {
                records.step(run, "WeKnora", "降级", before);
                context.append("知识库不可用，不得推断具体条款。");
            }
        }
        if (!device.isBlank()
                && env.getProperty("app.openviking.enabled", Boolean.class, false)
                && !plan.intents().equals(Set.of("进度"))) {
            before = System.currentTimeMillis();
            try {
                var memory = this.memory.recall(device, query);
                context.append("\n历史参考 ").append(memory);
                records.step(run, "OpenViking", memory.keySet().toString(), before);
            } catch (RuntimeException e) {
                records.step(run, "OpenViking", "降级", before);
            }
        }
        return context.toString();
    }
}
