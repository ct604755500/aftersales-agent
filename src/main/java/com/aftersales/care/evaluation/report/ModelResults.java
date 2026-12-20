package com.aftersales.care.evaluation.report;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.evaluation.dataset.ModelScenario;
import com.aftersales.care.evaluation.evaluator.AnswerChecks;
import java.util.List;
import java.util.Map;

/** 按运行编号保存模型评测结果，方便回查当时的助手版本和实际用量。 */
public interface ModelResults {
    /** 保存每项检查的要求、结果和实际用时。通过运行编号可以查到这次评测的模型调用和费用。 */
    void save(
            Actor actor,
            ModelScenario test,
            String run,
            AnswerChecks score,
            long elapsed,
            int calls);

    /** 只列出当前用户的评测记录和当时的助手版本，方便按相同条件复测。 */
    List<Map<String, Object>> recent(Actor actor);
}
