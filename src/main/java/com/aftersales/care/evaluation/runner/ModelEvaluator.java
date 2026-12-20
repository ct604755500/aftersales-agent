package com.aftersales.care.evaluation.runner;

import static com.aftersales.care.domain.shared.BusinessRules.check;
import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.application.conversation.ChatRequest;
import com.aftersales.care.application.conversation.ChatResult;
import com.aftersales.care.application.conversation.ConversationService;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.evaluation.dataset.ModelScenario;
import com.aftersales.care.evaluation.evaluator.AnswerChecks;
import com.aftersales.care.evaluation.report.ModelResults;
import com.aftersales.care.observability.tracing.RunTrace;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 用实际对话流程测试指定版本的助手。每道题都从新会话开始，调用模型可能产生费用。 */
@Service
@RequiredArgsConstructor
public class ModelEvaluator {
    private final ConversationService conversations;
    private final RunTrace traceStore;
    private final ModelResults results;

    /** 内部人员只能查看自己执行的模型评测，无法读取其他人的测试问题。 */
    public List<Map<String, Object>> results(Actor actor) {
        actor.requireStaff();
        return results.recent(actor);
    }

    /** 每道题单独开启一段对话，避免前一题的答案影响结果。权限检查、工具限制和计费都与普通对话相同。 */
    public AnswerChecks evaluate(Actor actor, ModelScenario test) {
        actor.requireStaff();
        check(!test.model().equals("rules"), "请选择供应商模型");
        long before = System.currentTimeMillis();
        ChatResult result =
                conversations.chat(
                        actor,
                        new ChatRequest(
                                test.release(),
                                id(),
                                test.device(),
                                test.question(),
                                test.model(),
                                test.credential()));
        long elapsed = System.currentTimeMillis() - before;
        String run = result.run();
        List<String> tools =
                traceStore.steps(actor, run).stream()
                        .filter(row -> "只读工具".equals(row.get("stage")))
                        .map(row -> row.get("outcome").toString())
                        .toList();
        AnswerChecks score = AnswerChecks.score(test, result.answer(), tools, elapsed);
        results.save(actor, test, run, score, elapsed, tools.size());
        return score;
    }
}
