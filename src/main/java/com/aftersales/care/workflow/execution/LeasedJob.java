package com.aftersales.care.workflow.execution;

/**
 * 后台线程本次领取的任务。领取超时后，其他线程可以重新领取。
 *
 * @param id 任务编号，重试时沿用它查询原审批
 * @param claimId 对应的售后申请编号
 * @param task 回访或企业审批的任务类型
 * @param externalId 对方返回的流程编号，尚未取得时为空
 * @param attempts 此前连续失败的次数
 * @param lease 本次领取的截止时间。提交结果时核对它，防止旧请求覆盖新进度
 */
public record LeasedJob(
        String id, String claimId, String task, String externalId, int attempts, long lease) {}
