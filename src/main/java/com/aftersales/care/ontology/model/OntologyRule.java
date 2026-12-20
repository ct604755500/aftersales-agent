package com.aftersales.care.ontology.model;

import java.util.List;
import java.util.Set;

/** 一条关系描述两个业务对象，一条状态规则描述助手能建议哪些操作。key 是稳定标识，label 是给工作人员看的名称。 */
public record OntologyRule(
        String category,
        String key,
        String label,
        String from,
        String to,
        List<String> joins,
        Set<String> actions,
        boolean retired) {
    /** 创建或更新正常使用的定义。停用仅适用于线上新增条目，须单独提交审批。 */
    public OntologyRule(
            String category,
            String key,
            String label,
            String from,
            String to,
            List<String> joins,
            Set<String> actions) {
        this(category, key, label, from, to, joins, actions, false);
    }

    /** 保留原值生成停用提案，使审核人可以核对将从当前版本移除的条目。 */
    public OntologyRule retirement() {
        return new OntologyRule(category, key, label, from, to, joins, actions, true);
    }
}
