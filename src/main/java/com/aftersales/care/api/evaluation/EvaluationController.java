package com.aftersales.care.api.evaluation;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.evaluation.runner.EvaluationRunner;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 用预先标注的问题检查诉求识别和申请草稿，无需访问模型服务。 */
@RestController
@RequestMapping("/api/evaluations")
@RequiredArgsConstructor
public class EvaluationController {
    private final EvaluationRunner runner;

    /** 查看以前的意图识别测试，找出哪些问题的识别结果与预期不同。 */
    @GetMapping
    public List<Map<String, Object>> list(@SessionAttribute Actor actor) {
        return runner.results(actor);
    }

    /** 用预先标注的问题检查诉求识别和申请草稿。只运行本地规则，不调用付费模型。 */
    @PostMapping
    public Map<String, Object> evaluate(@SessionAttribute Actor actor) throws IOException {
        return runner.evaluate(actor);
    }
}
