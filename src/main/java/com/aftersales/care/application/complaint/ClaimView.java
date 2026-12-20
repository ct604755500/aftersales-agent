package com.aftersales.care.application.complaint;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDate;

/**
 * 售后列表中的一项申请。同一张服务单下的维修和退款共用 caseId，但各有自己的 id、进度和版本号。
 *
 * @param id 这项申请的编号，办理和查进度时使用
 * @param caseId 所属服务单号
 * @param kind 申请类型
 * @param state 当前办理状态
 * @param assignee 当前负责人或负责部门
 * @param revision 当前申请版本号，提交修改时原样带回
 * @param dueAt 当前步骤的截止时间，未计时时为空
 * @param updated 申请最后一次更新的时间
 * @param summary 提单时填写的问题描述
 * @param sourceClaim 发起关联申请时引用的原申请编号
 * @param creator 提单账号
 * @param opened 服务单创建时间
 * @param device 关联设备编号，等待补录时为空
 * @param company 客户所属企业
 * @param label 设备名称
 * @param site 设备所在地点
 * @param saleNo 销售订单号
 * @param warrantyUntil 设备档案里的保修截止日期
 */
public record ClaimView(
        String id,
        @JsonProperty("case_id") String caseId,
        String kind,
        String state,
        String assignee,
        int revision,
        @JsonProperty("due_at") Long dueAt,
        long updated,
        String summary,
        @JsonProperty("source_claim") String sourceClaim,
        String creator,
        long opened,
        String device,
        String company,
        String label,
        String site,
        @JsonProperty("sale_no") String saleNo,
        @JsonProperty("warranty_until") LocalDate warrantyUntil) {}
