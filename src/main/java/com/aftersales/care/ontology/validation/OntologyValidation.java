package com.aftersales.care.ontology.validation;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import java.util.Map;

/** 检查客户常用的说法是否能唯一对应到一种业务，避免同一个词触发两种解释。 */
public final class OntologyValidation {
    /** 加载词表时检查每个别名和业务类型的对应关系，检查结果由调用方保存。 */
    private OntologyValidation() {}

    /** 别名和类型都要填写。同一说法可以重复指向同一种诉求，但不能同时指向两种不同的诉求。 */
    public static void add(Map<String, String> labels, String alias, String kind) {
        check(!alias.isBlank() && !kind.isBlank(), "意图或别名为空");
        String previous = labels.putIfAbsent(alias, kind);
        check(previous == null || previous.equals(kind), "同义词绑定多个意图");
    }
}
