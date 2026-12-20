package com.aftersales.care.agent.context;

import com.aftersales.care.ontology.model.IntentPlan;

/**
 * 本轮回答可以使用的业务资料。
 *
 * @param device 已核对的设备编号
 * @param facts 提供给只读工具的订单、维修记录或运营统计
 * @param answer 本地规则模式下直接显示给用户的回答
 * @param plan 从本轮问题中识别的待办事项和操作限制
 */
public record ServiceContext(String device, String facts, String answer, IntentPlan plan) {}
