package com.aftersales.care.domain.complaint;

/**
 * 判断当前操作能否继续时，除申请状态外还需要核对的信息。
 *
 * @param deadline 下一步的正常办理期限
 * @param externalApproval 是否交给企业审批系统处理
 * @param recentReminder 近一小时内是否已经催办过
 * @param requester 本轮送审人，用来防止自己审批自己的申请
 * @param openSibling 同一设备是否还有同类申请正在办理，重开前需要检查
 */
public record TransitionFacts(
        long deadline,
        boolean externalApproval,
        boolean recentReminder,
        String requester,
        boolean openSibling) {}
