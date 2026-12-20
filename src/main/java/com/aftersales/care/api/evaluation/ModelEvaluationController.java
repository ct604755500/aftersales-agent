package com.aftersales.care.api.evaluation;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.evaluation.dataset.ModelScenario;
import com.aftersales.care.evaluation.evaluator.AnswerChecks;
import com.aftersales.care.evaluation.runner.ModelEvaluator;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 用指定的模型实际回答一道测试题，检查回答、工具和耗时并保存结果。 */
@RestController
@RequestMapping("/api/evaluations/model")
@RequiredArgsConstructor
public class ModelEvaluationController {
    private final ModelEvaluator evaluator;

    /** 查看当前内部账号执行过的模型测试，方便对比助手版本。 */
    @GetMapping
    public List<Map<String, Object>> results(@SessionAttribute Actor actor) {
        return evaluator.results(actor);
    }

    /** 用指定模型单独问一次测试问题，检查回答内容、工具调用和用时。这次调用可能产生费用。 */
    @PostMapping
    public AnswerChecks execute(
            @SessionAttribute Actor actor, @Valid @RequestBody ModelScenario scenario) {
        return evaluator.evaluate(actor, scenario);
    }
}
