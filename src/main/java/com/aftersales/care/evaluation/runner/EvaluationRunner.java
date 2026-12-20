package com.aftersales.care.evaluation.runner;

import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.agent.intent.IntentAnalyzer;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.evaluation.dataset.IntentDataset;
import com.aftersales.care.evaluation.evaluator.IntentEvaluator;
import com.aftersales.care.evaluation.report.EvaluationReports;
import com.aftersales.care.ontology.model.IntentPlan;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 逐题运行意图识别规则，记录哪道题理解错了、哪道题生成了不该有的草稿。 */
@Service
@RequiredArgsConstructor
public class EvaluationRunner {
    private final IntentAnalyzer graph;
    private final EvaluationReports reports;

    /** 确认当前用户是内部人员后，返回历次规则测试结果。 */
    public List<Map<String, Object>> results(Actor actor) {
        actor.requireStaff();
        return reports.recent();
    }

    /** 用实际对话中的意图识别器逐题测试，统计诉求和草稿都正确的题数。这个过程不调用模型。 */
    public Map<String, Object> evaluate(Actor actor) throws IOException {
        actor.requireStaff();
        List<String> rows = IntentDataset.rows();
        int passed = 0;
        StringBuilder details = new StringBuilder();
        for (String line : rows) {
            String[] cols = line.split("\\t");
            IntentPlan plan = graph.parse(cols[0]);
            boolean ok = IntentEvaluator.matches(plan, cols);
            if (ok) passed++;
            details.append(ok ? "通过 " : "失败 ")
                    .append(cols[0])
                    .append(" → ")
                    .append(plan.intents())
                    .append(" 草稿 ")
                    .append(plan.drafts())
                    .append("\n");
        }
        reports.recordResult(id(), rows.size(), passed, details.toString());
        return Map.of("passed", passed, "cases", rows.size());
    }
}
