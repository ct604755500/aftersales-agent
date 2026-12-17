package com.lanhao.care.ontology.model;

import java.util.*;

/**
 * 一次提问识别出的诉求。页面可以据此预填申请，但仍需用户核对并提交。
 *
 * @param intents 用户提到了哪些业务
 * @param excluded 用户明确表示不需要哪些业务
 * @param drafts 可以放在同一张申请表中让用户核对的事项
 * @param tasks 分别针对不同设备或申请的任务，多台设备的任务不能合并提交
 */
public record IntentPlan(
        Set<String> intents, Set<String> excluded, Set<String> drafts, List<BusinessTask> tasks) {
    /** 只测试意图词表或使用非售后助手时，无需生成具体的办理任务。 */
    public IntentPlan(Set<String> intents, Set<String> excluded, Set<String> drafts) {
        this(intents, excluded, drafts, List.of());
    }
}
