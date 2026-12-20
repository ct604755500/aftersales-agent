package com.aftersales.care.evaluation.evaluator;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.ontology.model.IntentPlan;
import java.util.Set;

/** 对照标注检查助手有没有理解客户想办什么，以及是否应该准备申请草稿。 */
public final class IntentEvaluator {
    /** 每次只判断一道题，结果不依赖前一道题。 */
    private IntentEvaluator() {}

    /** 识别出的诉求和草稿都必须与预期一致，多一项或少一项都算失败。草稿列填短横线表示不应生成草稿。 */
    public static boolean matches(IntentPlan plan, String[] cols) {
        check(cols.length == 3, "评测列数错误");
        return plan.intents().equals(Set.of(cols[1].split(",")))
                && plan.drafts()
                        .equals(cols[2].equals("-") ? Set.of() : Set.of(cols[2].split(",")));
    }
}
