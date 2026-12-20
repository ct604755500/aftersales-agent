package com.aftersales.care.application.conversation;

import com.aftersales.care.ontology.model.IntentPlan;
import java.util.Set;

/**
 * 本次提问的处理结果。页面根据任务计划显示办理入口，不从回答文字里猜测要执行的操作。
 *
 * @param run 这一次提问的运行编号，用来查耗时和调用记录
 * @param answer 展示给用户的回答
 * @param plan 识别到的诉求和待核对任务。非售后助手不生成办理任务
 * @param device 已确认的设备编号。尚未选定或同时提到多台设备时可以为空
 */
public record ChatResult(String run, String answer, IntentPlan plan, String device) {
    static final IntentPlan EMPTY_PLAN = new IntentPlan(Set.of(), Set.of(), Set.of());
}
