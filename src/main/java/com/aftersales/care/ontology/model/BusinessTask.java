package com.aftersales.care.ontology.model;

import java.util.List;

/**
 * 客户一句话中需要单独处理的一件事。例如“查退款进度，再催一下维修”会得到两个任务。
 *
 * @param kind 业务类型，例如维修、退款
 * @param object 这项任务针对的业务对象，例如退款申请
 * @param action 用户想做的动作，例如查询或撤回
 * @param reason 根据原话推测的原因，还要核实
 * @param device 任务关联的设备编号，未确定时为空
 * @param claimId 能唯一确定的原申请编号，否则为空
 * @param reference 是否已找到客户指的是哪台设备
 * @param constraints 客户明确不允许做的事，例如不要取消原投诉
 * @param requiredFacts 办理前应核对的资料，例如订单和维修记录
 * @param skill 处理这类问题的技能名称
 * @param tool 可用来查资料的工具名称，不代表已经调用
 * @param workflow 对应的业务流程编号，不代表已经发起审批
 * @param confirmationRequired 是否需要客户进一步确认
 * @param status 任务目前能否办理，例如待选设备或已有在途
 * @param result 展示给用户的核对结果或下一步提示
 */
public record BusinessTask(
        String kind,
        String object,
        String action,
        String reason,
        String device,
        String claimId,
        String reference,
        List<String> constraints,
        List<String> requiredFacts,
        String skill,
        String tool,
        String workflow,
        boolean confirmationRequired,
        String status,
        String result) {}
