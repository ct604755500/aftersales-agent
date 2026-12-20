package com.aftersales.care.application.complaint;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 服务时间线上的一次操作。
 *
 * @param seq 操作记录的顺序号
 * @param claimId 对应的售后申请编号
 * @param action 做了什么操作
 * @param actor 操作账号或执行任务的系统标识
 * @param note 办理说明或审核意见
 * @param happened 操作发生时的毫秒时间戳
 * @param trace 用来查找本次操作相关日志的追踪号
 */
public record EventView(
        long seq,
        @JsonProperty("claim_id") String claimId,
        String action,
        String actor,
        String note,
        long happened,
        String trace) {}
